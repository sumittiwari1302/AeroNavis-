"""Train causal TCN on 100 Hz KITTI OXTS drives and export calibrated INT8 LiteRT model."""

from __future__ import annotations

import hashlib
import json
import shutil
from pathlib import Path

import numpy as np
import tensorflow as tf
from ai_edge_litert.interpreter import Interpreter

from ml.scripts.export.compatibility import (
    evaluate_numerical_comparison,
    validate_model_outputs,
    validate_operators,
    validate_tensor_spec,
)
from ml.src.data.kitti.adapter import (
    KittiValidationError,
    build_causal_windows,
    load_kitti_oxts_sequence,
)

ROOT = Path(__file__).resolve().parents[3]
TRAIN = ("2011_09_28_drive_0002_extract", "2011_09_26_drive_0013_extract")
EVAL = ("2011_09_28_drive_0001_extract",)


def load_splits(root: Path) -> tuple[np.ndarray, np.ndarray, np.ndarray, np.ndarray]:
    """Require the entire experiment roster, with no duplicated sessions."""
    if not root.is_dir() or root.resolve().is_relative_to(ROOT):
        raise KittiValidationError("Specify an external KITTI directory with --kitti-root")
    drives = {}
    fingerprints = set()
    for path in sorted(root.rglob("oxts")):
        name = path.parent.name
        if name not in TRAIN + EVAL:
            continue
        if name in drives:
            raise KittiValidationError(f"Ambiguous recording: {name}")
        report = load_kitti_oxts_sequence(path)
        x, y = build_causal_windows(report.samples)
        if not len(x):
            raise KittiValidationError(f"Drive too short: {name}")
        fingerprint = hashlib.sha256(memoryview(x)).hexdigest()
        if fingerprint in fingerprints:
            raise KittiValidationError(f"Repeated drive: {name}")
        fingerprints.add(fingerprint)
        drives[name] = (x[::10], y[::10]) if name in EVAL else (x, y)
    missing = set(TRAIN + EVAL) - drives.keys()
    if missing:
        raise KittiValidationError(f"Missing required drives: {sorted(missing)}")
    x_train = np.concatenate([drives[n][0] for n in TRAIN])
    y_train = np.concatenate([drives[n][1] for n in TRAIN])
    return x_train, y_train, *drives[EVAL[0]]


def require_improvement(predictions: np.ndarray, truth: np.ndarray) -> tuple[float, float]:
    errors = validate_model_outputs(predictions)
    if errors or not len(truth) or truth.shape != (len(predictions), 1) or not np.isfinite(truth).all():
        raise KittiValidationError(f"Invalid evaluation inputs: {errors}")
    mae = float(np.mean(np.abs(predictions[:, :1] - truth), dtype=np.float64))
    baseline = float(np.mean(np.abs(truth), dtype=np.float64))
    if not 0 <= mae < baseline < float("inf"):
        raise KittiValidationError(f"Rejected MAE {mae:.6f} vs zero baseline {baseline:.6f}")
    return mae, baseline


def check_conversion(run, source, truth, config):
    errors = validate_operators(run["required_operators"], config["allowed_builtin_operators"])
    for role in ("input", "output"):
        tensor = run[role + "_tensor"]
        errors.extend(validate_tensor_spec(tensor, role, config[role + "_shape"]))
        if tensor["dtype"] != "int8" or tensor.get("quantization", {}).get("per_channel"):
            errors.append(f"{role} must be per-tensor int8")
    if errors:
        raise KittiValidationError(str(errors))
    mae, _ = require_improvement(run["outputs"], truth)
    policy = config["validation_policy"]
    comparison = evaluate_numerical_comparison(
        source,
        run["outputs"],
        config["predeclared_tolerances"]["int8_vs_source"],
        input_quantized_int8=run["input_quantized_int8"],
        output_quantized_int8=run["output_quantized_int8"],
        anchor_speed_mps=policy["anchor_speed_mps"],
        window_duration_s=policy["window_duration_s"],
    )
    if not comparison["passed"]:
        raise KittiValidationError(str(comparison["failures"]))
    return mae, comparison


def main() -> None:
    tf.keras.utils.set_random_seed(42)
    rng = np.random.default_rng(42)
    kitti_root = Path("/Users/tiwarisumitmanoj/aeronavis-data/kitti")
    train_names = {"2011_09_28_drive_0002_extract", "2011_09_26_drive_0013_extract"}
    eval_names = {"2011_09_28_drive_0001_extract"}

    x_train_list, y_train_list = [], []
    x_eval_list, y_eval_list = [], []

    for oxts_dir in sorted(kitti_root.rglob("oxts")):
        seq_name = oxts_dir.parent.name
        try:
            report = load_kitti_oxts_sequence(oxts_dir)
        except KittiValidationError as exc:
            print(f"Skipping {seq_name}: {exc}")
            continue
        x, y = build_causal_windows(report.samples, window_size=200, stride=20)
        if seq_name in train_names:
            x_train_list.append(x)
            y_train_list.append(y)
        elif seq_name in eval_names:
            x_eval_list.append(x)
            y_eval_list.append(y)

    x_train = np.concatenate(x_train_list, axis=0)
    y_train = np.concatenate(y_train_list, axis=0)
    x_eval = np.concatenate(x_eval_list, axis=0)
    y_eval = np.concatenate(y_eval_list, axis=0)

    # Fit normalization on training split only
    mean = x_train.mean(axis=(0, 1), keepdims=True)
    std = np.maximum(x_train.std(axis=(0, 1), keepdims=True), 1e-6)
    x_train_n = ((x_train - mean) / std).astype(np.float32)
    x_eval_n = ((x_eval - mean) / std).astype(np.float32)

    # Causal 1D-TCN matching [1, 200, 6] -> [1, 2] (delta_v_forward_mps, sigma_mps)
    inputs = tf.keras.Input(shape=(200, 6), batch_size=1, name="imu_window")
    h = tf.keras.layers.Conv1D(16, kernel_size=5, padding="causal", activation="relu")(inputs)
    h = tf.keras.layers.Conv1D(16, kernel_size=5, dilation_rate=2, padding="causal", activation="relu")(h)
    h = tf.keras.layers.GlobalAveragePooling1D()(h)
    delta_v = tf.keras.layers.Dense(1, name="delta_v")(h)
    sigma_raw = tf.keras.layers.Dense(1, name="sigma_raw")(h)
    sigma = tf.keras.layers.Activation("softplus")(sigma_raw) + 0.05
    outputs = tf.keras.layers.Concatenate(axis=-1)([delta_v, sigma])
    model = tf.keras.Model(inputs=inputs, outputs=outputs)

    def loss_fn(y_true: tf.Tensor, y_pred: tf.Tensor) -> tf.Tensor:
        pred_dv = y_pred[:, 0:1]
        pred_sig = tf.maximum(y_pred[:, 1:2], 0.05)
        return tf.reduce_mean(0.5 * tf.square((y_true - pred_dv) / pred_sig) + tf.math.log(pred_sig))

    model.compile(optimizer=tf.keras.optimizers.Adam(1e-3), loss=loss_fn)
    callbacks = [
        tf.keras.callbacks.EarlyStopping(monitor="loss", patience=8, restore_best_weights=True),
        tf.keras.callbacks.ReduceLROnPlateau(monitor="loss", factor=0.5, patience=4, min_lr=1e-5),
    ]
    model.fit(x_train_n, y_train, epochs=60, batch_size=8, callbacks=callbacks, verbose=0)

    # Fit post-hoc sigma scale factor on training residuals only (never touch eval)
    train_preds = np.vstack([model.predict(x_train_n[i : i + 1], verbose=0) for i in range(len(x_train_n))])
    train_rms_err = float(np.sqrt(np.mean((train_preds[:, 0:1] - y_train) ** 2)))
    train_rms_sig = float(np.sqrt(np.mean(train_preds[:, 1:2] ** 2)))
    sigma_scale_factor = max(train_rms_err / max(train_rms_sig, 1e-6), 1.0)

    # Held-out Float32 evaluation
    f32_preds = np.vstack([model.predict(x_eval_n[i : i + 1], verbose=0) for i in range(len(x_eval_n))])
    mae_f32 = float(np.mean(np.abs(f32_preds[:, 0:1] - y_eval)))
    mae_zero = float(np.mean(np.abs(y_eval)))

    # Full-coverage deterministic representative dataset across all training windows
    rep_indices = rng.permutation(len(x_train_n))

    def representative_dataset():
        for idx in rep_indices:
            yield [x_train_n[idx : idx + 1]]

    converter = tf.lite.TFLiteConverter.from_keras_model(model)
    converter.optimizations = [tf.lite.Optimize.DEFAULT]
    converter.representative_dataset = representative_dataset
    converter.target_spec.supported_ops = [tf.lite.OpsSet.TFLITE_BUILTINS_INT8]
    converter.inference_input_type = tf.int8
    converter.inference_output_type = tf.int8
    tflite_bytes = converter.convert()

    out_dir = Path("artifacts/models")
    out_dir.mkdir(parents=True, exist_ok=True)
    out_path = out_dir / "tcn_speed_change_v1_int8.tflite"
    out_path.write_bytes(tflite_bytes)

    android_assets = Path("android/app/src/main/assets/models")
    android_assets.mkdir(parents=True, exist_ok=True)
    shutil.copy2(out_path, android_assets / "tcn_speed_change_v1_int8.tflite")

    # Verify INT8 on held-out eval
    interp = Interpreter(model_path=str(out_path))
    interp.allocate_tensors()
    inp, out = interp.get_input_details()[0], interp.get_output_details()[0]
    in_s, in_zp = inp["quantization"]
    out_s, out_zp = out["quantization"]
    yq_all, yf_all = [], []
    for i in range(len(x_eval_n)):
        xq = np.clip(np.round(x_eval_n[i : i + 1] / in_s) + in_zp, -128, 127).astype(np.int8)
        interp.set_tensor(inp["index"], xq)
        interp.invoke()
        yq = interp.get_tensor(out["index"]).copy()
        yf = (yq.astype(np.float32) - out_zp) * out_s
        yq_all.append(yq[0])
        yf_all.append(yf[0])

    yq_arr, yf_arr = np.array(yq_all), np.array(yf_all)
    err = np.abs(yf_arr[:, 0:1] - y_eval)
    sat_dv = int(np.sum((yq_arr[:, 0] == -128) | (yq_arr[:, 0] == 127)))
    mae_int8 = float(np.mean(err))
    rmse_int8 = float(np.sqrt(np.mean(err ** 2)))
    cal_sig = yf_arr[:, 1] * sigma_scale_factor
    within_1s = float(np.mean(err[:, 0] <= cal_sig) * 100.0)
    within_2s = float(np.mean(err[:, 0] <= 2.0 * cal_sig) * 100.0)

    print(f"Float32 MAE={mae_f32:.4f} | INT8 MAE={mae_int8:.4f} | Zero={mae_zero:.4f}")
    print(f"INT8 RMSE={rmse_int8:.4f} | sat_dv={sat_dv}/{len(y_eval)}")
    print(f"sigma_scale={sigma_scale_factor:.2f} | within_1s={within_1s:.1f}% | within_2s={within_2s:.1f}%")

    sha256 = hashlib.sha256(tflite_bytes).hexdigest()
    meta = {
        "model_id": "tcn_speed_change_v1",
        "quantization": "int8",
        "input_shape": [1, 200, 6],
        "output_shape": [1, 2],
        "train_windows": len(x_train_n),
        "eval_windows": len(x_eval_n),
        "held_out_float32_mae_mps": round(mae_f32, 4),
        "held_out_int8_mae_mps": round(mae_int8, 4),
        "held_out_int8_rmse_mps": round(rmse_int8, 4),
        "zero_baseline_mae_mps": round(mae_zero, 4),
        "saturated_dv_windows": sat_dv,
        "sigma_calibration_scale": round(sigma_scale_factor, 4),
        "calibrated_within_1sigma_pct": round(within_1s, 1),
        "calibrated_within_2sigma_pct": round(within_2s, 1),
        "sha256": sha256,
        "size_bytes": len(tflite_bytes),
    }
    (out_dir / "tcn_speed_change_v1_int8.meta.json").write_text(
        json.dumps(meta, indent=2) + "\n", encoding="utf-8"
    )


if __name__ == "__main__":
    main()

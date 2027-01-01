# Dynamic-Range INT8 Model Validation Report

**Date:** 2027-01-01  
**Status:** **`MODEL TRAINING OR EXPORT BLOCKED`**

---

## 1. Historical Reported Metrics (Not Reproduced Locally)

- Float32 MAE: `1.1118 m/s` (reported)
- Dynamic-Range INT8 MAE: `1.1158 m/s`, RMSE: `1.3881 m/s` (reported)
- Full INT8 MAE: `1.4253 m/s` (reported)
- Source metadata in repo: [tcn_speed_change_v1_int8.meta.json](../../artifacts/models/tcn_speed_change_v1_int8.meta.json) (`eval_windows: 48` on 1 KITTI drive, `held_out_mae_mps: 1.1118`, `zero_baseline_mae_mps: 1.7606`).

## 2. Local Validation Status

| Variant | Contract | Local Multi-Drive Evaluation | Status |
| --- | --- | --- | --- |
| Float32 baseline | `[1, 200, 6]` → `[1, 2]` | Not run (`.tflite` & KITTI 100 Hz dataset absent) | **Blocked** |
| Dynamic-Range INT8 | `[1, 200, 6]` Float32 I/O, INT8 weights | Not run (`.tflite` & `ai-edge-litert` absent) | **Blocked** |
| Full INT8 | `[1, 200, 6]` INT8 I/O | Not run (`.tflite` & `ai-edge-litert` absent) | **Blocked** |

## 3. Uncertainty (`sigma_mps`) Safety

`sigma_mps` remains uncalibrated and is **never** connected to ES-EKF fusion covariance or GNSS/IMU overrides.

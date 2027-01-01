# 02 — ML Artifact and LiteRT Verification

---

## 1. Model Artifact & Provenance Matrix

| Requirement | Expected | Observed Evidence | Status |
| --- | --- | --- | --- |
| Exported Dyn-INT8 `.tflite` | `artifacts/models/tcn_speed_change_v1_dyn_int8.tflite` | File absent (`ls -la artifacts/models/` shows only `tcn_speed_change_v1_int8.meta.json`) | `BLOCKED` |
| Bundled Android `.tflite` | `android/app/src/main/assets/models/tcn_speed_change_v1_dyn_int8.tflite` | Directory `android/app/src/main/assets/` absent | `BLOCKED` |
| SHA-256 verification | `01f5d797cd398656b0f2052641a457251986461e83f2aa3869a77078879f822a` | Cannot verify absent binary; `verify_model_artifact.py` exists for future checks | `BLOCKED` |
| Model contract & config | `ml/configs/export_litert_v1.json` | Verified: `[1, 200, 6]` Float32 in, `[1, 2]` (`delta_v_forward_mps`, `sigma_mps`), bounds `[-30, 30]` and `[0.01, 20.0]` | `PASS` |
| Full INT8 metadata | `artifacts/models/tcn_speed_change_v1_int8.meta.json` | Preserved (`quantization: "int8"`, `size_bytes: 8744`, `held_out_int8_mae_mps: 1.4253`) | `PASS` |
| LiteRT Android dependency | `com.google.ai.edge.litert:litert:1.0.1` | Present in `android/app/build.gradle.kts` (duplicate line fixed on audit branch) | `PASS` |
| LiteRT runtime wrappers | Float32 I/O `[1, 200, 6]` → `[1, 2]` | Implemented in `LiteRtMotionModelRuntime.kt`, `LiteRtDynamicRangeRunner.kt`, `MotionModelRuntime.kt` | `PARTIAL` |
| Release baseline approval | Allow `.tflite` in APK when qualified | `android/app/release/check_baseline.py` rejects `.tflite` and `TFL3` magic headers | `BLOCKED` |

## 2. Runtime Architecture Observation

Three separate runtime abstractions coexist in `android/app/src/main/kotlin/org/aeronavis/app/motion/adapter/`:
1. `MotionModelRuntime` / `DisabledMotionModelRuntime` / `GatedExperimentalMotionBridge` (`MotionModelRuntime.kt`)
2. `DynamicRangeInferenceBackend` / `GoogleLiteRtBackend` / `DynamicRangeTcnSession` (`LiteRtDynamicRangeRunner.kt`)
3. `LiteRtMotionModelRuntime` (`LiteRtMotionModelRuntime.kt`, added by PR `#209`)

While each validates `[1, 200, 6]` / `[1, 2]` Float32 tensors and keeps `sigmaCalibratedForFusion = false`, they should be consolidated behind one canonical runtime interface before production wiring.

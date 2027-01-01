# Dynamic-Range INT8 Deployment Readiness Assessment

**Candidate Artifact:** `artifacts/models/tcn_speed_change_v1_dyn_int8.tflite`  
**Reported SHA-256:** `01f5d797cd398656b0f2052641a457251986461e83f2aa3869a77078879f822a`  
**Date:** 2027-01-01  
**Final Qualification Status:** **`BLOCKED`**

---

## 1. Seven-Point Engineering Assessment

| Question | Answer | Evidence Category |
| --- | --- | --- |
| 1. Is the exact Dynamic-Range INT8 artifact valid? | **No / Unverified.** Neither `artifacts/models/tcn_speed_change_v1_dyn_int8.tflite` nor `android/app/src/main/assets/models/tcn_speed_change_v1_dyn_int8.tflite` exists in the workspace, so SHA-256 and FlatBuffer tensor/operator/quantization details could not be verified. | **Blocked** |
| 2. Is it correctly integrated into the Android application? | **No.** `MotionWindowAdapter.kt` implements `[1, 200, 6]` windowing and `[1, 2]` bounds checking, but is not wired into `TripMotion.kt` / `TripService.kt`, and `:app` has no LiteRT `Interpreter` dependency or asset loader. | **Inferred from code inspection** |
| 3. Does Android produce numerically consistent outputs with Python? | **Partially.** Contract/codec parity (`verify_parity.py`) passed; live Python-vs-Android `.tflite` inference parity is **not tested** due to missing `.tflite` binary and LiteRT runtime. | **Verified by automated test** (codec) / **Blocked** (inference) |
| 4. Does it run reliably on physical Android hardware? | **Unknown.** No Android device is connected (`adb not found or no device`) and no LiteRT runtime is wired. | **Not tested** / **Blocked** |
| 5. How does it perform across independent held-out drives? | **Insufficient 100 Hz evidence.** Only 1 KITTI drive (`48` windows) is recorded in `tcn_speed_change_v1_int8.meta.json`; multi-drive Float32 vs Dyn-INT8 vs Full-INT8 comparison is blocked pending external 100 Hz drives. | **Blocked** |
| 6. Is its output currently safe to consume in the navigation fusion pipeline? | **Safe only because it is isolated.** `sigma_mps` is uncalibrated and is **not** wired into fusion covariance or live guidance (`PerDeviceAssistancePolicy` defaults to disabled). | **Inferred from code inspection** |
| 7. What remains before mounted-car field validation? | (1) Restore/verify `tcn_speed_change_v1_dyn_int8.tflite` (`01f5d797...`), (2) wire LiteRT `Interpreter` + `MotionWindowAdapter` behind `PerDeviceAssistancePolicy`, (3) pass Python/Android parity & `./gradlew testDebugUnitTest`, (4) run multi-drive 100 Hz evaluation, and (5) benchmark on physical API 29+ Android hardware. | **Blocked** |

---

## 2. Test Execution Summary

- `PYTHONPATH=. .venv/bin/python android/app/motion/adapter/verify_parity.py`: **PASS**
- `PYTHONPATH=. .venv/bin/python -m unittest discover -s ml/tests -v`: **75 passed, 1 skipped, 3 errored** (`ModuleNotFoundError: No module named 'pytest'` in `test_pilot_timing.py`, `test_sampling_integrity.py`, `test_kitti_gate.py`).
- `cd android && ./gradlew testDebugUnitTest`: **Blocked** locally (`gradle-9.1.0-all.zip` download timeout from `services.gradle.org`).

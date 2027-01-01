# Dynamic-Range INT8 Next Steps

**Date:** 2027-01-01  
**Current Status:** **`ARTIFACT NOT FOUND — RE-EXPORT REQUIRED`**

---

## Exact Sequence to Unblock

1. **Recover or re-export the `.tflite` artifact:**
   - Either copy `tcn_speed_change_v1_dyn_int8.tflite` (`sha256: 01f5d797cd398656b0f2052641a457251986461e83f2aa3869a77078879f822a`) from `/Users/tiwarisumitmanoj/Aero` (or CI artifact storage) and verify `shasum -a 256`, **or** re-export from the frozen checkpoint in an isolated Python 3.11/3.12 environment (`ml/requirements-export.txt`).
2. **Verify FlatBuffer & multi-drive parity:**
   - Inspect input/output tensors (`[1, 200, 6]` Float32 → `[1, 2]` Float32), quantized weights, and builtins, then compare Python vs Android inference across multiple independent 100 Hz held-out drives.
3. **Wire LiteRT safely behind `PerDeviceAssistancePolicy`:**
   - Add LiteRT dependency to `android/app/build.gradle.kts`, load the asset via `AssetManager` with `Interpreter.close()` in `TripMotion.stop()`, keep `sigma_mps` isolated from fusion covariance, and update `check_baseline.py` only after qualification passes.
4. **Run Android tests & physical hardware benchmark:**
   - Execute `cd android && ./gradlew testDebugUnitTest` in CI or with cached Gradle 9.1.0, and run on-device latency/memory/thermal benchmarks via `adb` on API 29+ hardware.

# Android LiteRT Implementation Report

**Date:** 2027-01-01  
**Module:** `:app` (`android/app/`)

---

## 1. Implemented LiteRT Runtime

- Added `com.google.ai.edge.litert:litert:1.0.1` to [build.gradle.kts](../../android/app/build.gradle.kts).
- Implemented [LiteRtDynamicRangeRunner.kt](../../android/app/src/main/kotlin/org/aeronavis/app/motion/adapter/LiteRtDynamicRangeRunner.kt):
  - `DynamicRangeTensorSpec`: Enforces `[1, 200, 6]` `DataType.FLOAT32` input and `[1, 2]` `DataType.FLOAT32` output (explicitly rejecting Full INT8 I/O tensors).
  - `GoogleLiteRtBackend`: Loads `.tflite` models from Android `AssetManager` into a direct `ByteBuffer`, validates tensor shapes/types on load, runs `Interpreter.run(...)` under `synchronized(lock)` with exception guarding, and closes `Interpreter` cleanly on `close()`.
  - `DynamicRangeTcnSession`: Gates inference behind [PerDeviceAssistancePolicy.kt](../../android/app/src/main/kotlin/com/aeronavis/app/trip/assistance/PerDeviceAssistancePolicy.kt), builds `[1, 200, 6]` Float32 windows via [MotionWindowAdapter.kt](../../android/app/src/main/kotlin/org/aeronavis/app/motion/adapter/MotionWindowAdapter.kt), validates finite bounds (`deltaVForwardMps in -30.0..30.0`, `sigmaMps in 0.01..20.0`), and keeps `sigmaCalibratedForFusion = false`.
- Added unit tests in [LiteRtDynamicRangeRunnerTest.kt](../../android/app/src/test/kotlin/org/aeronavis/app/motion/adapter/LiteRtDynamicRangeRunnerTest.kt).

## 2. Coordination with PR #205 & Remaining Wiring

- Developed independently on `feat/dynamic-range-litert-inference` without modifying PR #205 (`feat/dyn-int8-recovery-and-readiness`).
- `TripMotion.kt` / `TripService.kt` live wiring and `check_baseline.py` asset inventory approval remain gated until `tcn_speed_change_v1_dyn_int8.tflite` is recovered/exported and qualified.

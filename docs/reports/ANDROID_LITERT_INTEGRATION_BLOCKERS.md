# Android LiteRT Integration Blockers

**Date:** 2027-01-01  
**Status:** **`BLOCKED`**

---

## 1. Code-Inspection Findings

| Component | Current State | Blocker / Gap |
| --- | --- | --- |
| `android/app/build.gradle.kts` | No TensorFlow Lite / LiteRT dependency | Requires adding a compatible LiteRT dependency (e.g., `com.google.ai.edge.litert:litert`) once the `.tflite` artifact is verified. |
| `MotionWindowAdapter.kt` | Implements `[1, 200, 6]` Float32/Int8 windowing and `[1, 2]` output bounds | Not instantiated or called by `TripMotion.kt`, `TripService.kt`, or `TripController.kt`. Experimental runtime seam added in [MotionModelRuntime.kt](../../android/app/src/main/kotlin/org/aeronavis/app/motion/adapter/MotionModelRuntime.kt) (`DisabledMotionModelRuntime` + `GatedExperimentalMotionBridge`). |
| `TripMotion.kt` / `TripService.kt` | Runs `SensorCaptureAdapter` → `SensorTimeline` → `ParkedWindow` / `RestAlignmentEstimator` | No asset loader, LiteRT `Interpreter` lifecycle, or `close()` teardown hook on `TripMotion.stop()`. |
| `PerDeviceAssistancePolicy.kt` | Enforces `BASELINE_ONLY` on missing/corrupt/unpromoted/thermal/timing failures | Correct safety gate; must wrap any future experimental inference path and keep `sigma_mps` out of fusion covariance. |
| `android/app/release/check_baseline.py` | Fails release APK verification on any `.tflite` or `TFL3` magic-byte asset in `assets/` | Requires explicit release-inventory approval before any `.tflite` can ship in `assets/`. |

## 2. Environment & Hardware Blockers

- **Gradle wrapper (`gradle-9.1.0-all.zip`):** Download from `services.gradle.org` timed out on this machine; no system `gradle` is installed.
- **Android device / `adb`:** `adb not found or no device`; physical API 29+ device benchmarking is blocked until `adb` (Android SDK Platform-Tools) and a USB-connected device are available.

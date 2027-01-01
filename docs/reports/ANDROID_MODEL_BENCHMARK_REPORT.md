# Android Model Benchmark Report

**Date:** 2027-01-01  
**Status:** **`ANDROID RUNTIME BLOCKED` (No Physical Android Device & Missing `.tflite` Asset)**

---

## 1. Hardware & Tooling Status

- `adb devices -l`: `adb not found or no device`
- Local `./gradlew testDebugUnitTest`: Timed out fetching `gradle-9.1.0-all.zip` from `services.gradle.org`; verified via CI on PR.
- No desktop inference numbers are substituted for physical Android hardware measurements.

## 2. Reproducible On-Device Benchmark Procedure

1. Place verified `tcn_speed_change_v1_dyn_int8.tflite` into `android/app/src/main/assets/models/`.
2. Connect an API 29+ Android device (`adb devices -l`) and install the release/benchmark APK (`cd android && ./gradlew installRelease`).
3. Measure `GoogleLiteRtBackend.loadFromAsset(...)` init time, warm-up latency, median & P95 inference latency (`≤ 15 ms` target), RSS memory (`dumpsys meminfo`), CPU%, and 30-minute sustained thermal behavior.

# Android Model Runtime Benchmark

**Target Artifact:** `tcn_speed_change_v1_dyn_int8.tflite`  
**Benchmark Date:** 2027-01-01  
**Status:** **`BLOCKED` (No Physical Android Device & No `.tflite` / LiteRT Runtime Wired)**

---

## 1. Environment Check

| Item | Observed Result | Category |
| --- | --- | --- |
| `adb devices -l` | `adb not found or no device` | **Blocked** |
| Bundled `.tflite` asset | `android/app/src/main/assets/models/tcn_speed_change_v1_dyn_int8.tflite` missing | **Blocked** |
| Android LiteRT `Interpreter` wiring | Not implemented in `:app` | **Inferred from code inspection** |
| `./gradlew testDebugUnitTest` | Timed out fetching `gradle-9.1.0-all.zip` from `services.gradle.org` | **Blocked** |
| Physical Android hardware metrics | None collected (no substitution with desktop numbers) | **Not tested** |

---

## 2. Benchmark Metrics Table

| Metric | Target | Observed on Physical Android | Status |
| --- | --- | --- | --- |
| Model initialization time | `< 50 ms` | — | **Not tested** |
| Warm-up inference latency | Record | — | **Not tested** |
| Median inference latency | `< 10 ms` | — | **Not tested** |
| P95 inference latency | `≤ 15 ms` (`NFR-002`) | — | **Not tested** |
| Sustained inference (30-min drive) | `0` crashes, stable memory | — | **Not tested** |
| Peak RSS / memory delta | Record | — | **Not tested** |
| CPU utilisation & thermal impact | Record (`THERMAL_STATUS_*`) | — | **Not tested** |

---

## 3. Reproducible Physical Benchmark Procedure

Once `tcn_speed_change_v1_dyn_int8.tflite` is bundled, LiteRT is wired in `:app`, and a physical API 29+ Android device is connected over USB debugging:

1. Verify device connectivity:
   ```sh
   adb devices -l
   ```
2. Install the release/benchmark build on the connected device:
   ```sh
   cd android && ./gradlew installRelease
   ```
3. Run 50+ warm-up and 200+ timed `[1, 200, 6]` Float32 inferences on-device, recording `init_ms`, `warmup_ms`, `p50_ms`, `p95_ms`, `max_ms`, RSS memory (`dumpsys meminfo org.aeronavis.app`), CPU% (`top -n 1`), and thermal status (`dumpsys thermalservice`).
4. Run a 30-minute sustained capture trial and confirm zero `OutOfMemoryError`, zero interpreter leaks on `TripMotion.stop()`, and zero thermal crashes.

# Android Dynamic-Range INT8 End-to-End Audit

**Target Artifact:** `artifacts/models/tcn_speed_change_v1_dyn_int8.tflite`  
**Bundled Asset Path:** `android/app/src/main/assets/models/tcn_speed_change_v1_dyn_int8.tflite`  
**Reported SHA-256:** `01f5d797cd398656b0f2052641a457251986461e83f2aa3869a77078879f822a`  
**Audit Date:** 2027-01-01  
**Audit Outcome:** **`BLOCKED`**

---

## 1. Evidence Classification

| Check | Status | Category | Observation |
| --- | --- | --- | --- |
| `artifacts/models/tcn_speed_change_v1_dyn_int8.tflite` presence & SHA-256 | Missing (`No such file or directory`) | **Blocked** | File is not present in workspace (`*.tflite` is gitignored). Only `artifacts/models/tcn_speed_change_v1_int8.meta.json` (`sha256: 144838ad...`, `8744` bytes) exists. |
| `android/app/src/main/assets/models/tcn_speed_change_v1_dyn_int8.tflite` presence | Missing (`No such file or directory`) | **Blocked** | `android/app/src/main/assets/models/` does not exist in the repository. |
| FlatBuffer tensor/operator/quantization inspection | Not executed | **Blocked** | Neither `.tflite` binary nor `tensorflow` / `ai-edge-litert` runtime is present in `.venv`. |
| `SensorManager` → `SensorCaptureAdapter` → `SensorTimeline` → `TripMotion` | Implemented | **Inferred from code inspection** | `TripService.kt` registers `SensorCaptureAdapter` on a dedicated `HandlerThread("TripMotion")`, feeding `TripMotion.kt`. |
| `MotionWindowAdapter` (`[1, 200, 6]` windowing & `[1, 2]` output bounds) | Implemented (standalone) | **Inferred from code inspection** | `MotionWindowAdapter.kt` enforces 100 Hz grid (`10_000_000L` ns), boot-epoch reset, finite values, `deltaVForwardMps in -30.0..30.0`, `sigmaMps in 0.01..20.0`. |
| `MotionWindowAdapter` → LiteRT `Interpreter` → `TripMotion` / fusion | **Not connected** | **Inferred from code inspection** | `TripMotion.kt`, `TripService.kt`, and `TripController.kt` do not instantiate `MotionWindowAdapter` or any LiteRT `Interpreter`. `android/app/build.gradle.kts` has no LiteRT/TFLite dependency. |
| Release APK asset gate (`check_baseline.py`) | Enforced fail-closed | **Inferred from code inspection** | `android/app/release/check_baseline.py` rejects any `.tflite` or `TFL3` asset in `assets/` unless explicitly reviewed and added to the release inventory. |
| Fusion safety (`sigma_mps` isolation) | Safe (isolated) | **Inferred from code inspection** | `sigma_mps` is not fed into fusion covariance, GNSS/IMU gating, or `GuidancePolicyEngine`. `PerDeviceAssistancePolicy.kt` keeps model assistance disabled by default. |

---

## 2. Execution Path Trace

```text
Android SensorManager
  └─▶ SensorCaptureAdapter (TripService.kt / HandlerThread("TripMotion"))
        └─▶ SensorTimeline + ParkedWindow + RestAlignmentEstimator (TripMotion.kt)
              └─▶ [GAP] MotionWindowAdapter.kt is NOT wired into TripMotion
                    └─▶ [GAP] No LiteRT Interpreter / asset loader in :app
                          └─▶ [SAFE] No uncalibrated sigma_mps reaches fusion/guidance
```

---

## 3. Blockers Before Runtime Qualification

1. Place/export the verified `tcn_speed_change_v1_dyn_int8.tflite` artifact (`01f5d797...`) and run FlatBuffer inspection in a Python 3.12 + `ai-edge-litert` environment.
2. Add LiteRT runtime dependency to `android/app/build.gradle.kts`, implement an `AssetManager` + `AutoCloseable` interpreter wrapper around `MotionWindowAdapter`, and connect it behind `PerDeviceAssistancePolicy` (keeping `sigma_mps` out of fusion covariance).
3. Update `android/app/release/check_baseline.py` and asset SHA-256 inventory only after qualification passes.

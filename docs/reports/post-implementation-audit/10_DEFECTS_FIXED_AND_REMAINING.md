# 10 — Defects Fixed and Remaining

---

## 1. Defects Fixed on `audit/post-impl-verification`

1. **Duplicate LiteRT Dependency (`android/app/build.gradle.kts`):**
   - **Defect:** `implementation("com.google.ai.edge.litert:litert:1.0.1")` appeared twice (added by `#206` and again by `#209`).
   - **Fix:** Removed the duplicate line.
2. **Resource Leaks, Thread-Safety & Uncaught Inference Exceptions (`LiteRtMotionModelRuntime.kt`):**
   - **Defect:** `AssetFileDescriptor` and `FileInputStream` were never closed in `initialize()`; `Interpreter` leaked if tensor validation threw or `initialize()` was called repeatedly; `initialize()`/`infer()`/`close()` lacked synchronization; `interp.run()` could throw uncaught exceptions instead of failing closed.
   - **Fix:** Closed `AssetFileDescriptor` and `FileInputStream` with `.use {}`, closed `Interpreter` on validation failure or re-initialization, added `synchronized(lock)`, and wrapped `interp.run()` in `runCatching`. Added regression test `closeIsIdempotentAndResetsStateToDisabled` in [LiteRtMotionModelRuntimeTest.kt](../../../android/app/src/test/kotlin/org/aeronavis/app/motion/adapter/LiteRtMotionModelRuntimeTest.kt).

## 2. Remaining Defects & Blockers

1. **Unwired ML Runtime (`NOT IMPLEMENTED`):** `LiteRtMotionModelRuntime` / `GoogleLiteRtBackend` / `MotionWindowAdapter` / `PerDeviceAssistancePolicy` are not called by `TripMotion.kt` or `TripService.kt`, and three separate runtime wrappers exist in `motion/adapter/`.
2. **Missing `.tflite` Binary (`BLOCKED`):** `tcn_speed_change_v1_dyn_int8.tflite` is absent from `artifacts/models/` and `android/app/src/main/assets/models/`, and `check_baseline.py` blocks `.tflite` assets until explicitly approved.
3. **Placeholder R2 Catalog (`BLOCKED`):** `all_india_regions.json` uses placeholder hashes/URLs until a live Cloudflare R2 bucket is provisioned and populated.
4. **`RegionLifecycleManager` UI Wiring (`PARTIAL`):** `RegionLifecycleStatus.kt` is not yet surfaced in `MainActivity.kt` for storage/update/delete UI.
5. **Physical Device Testing (`BLOCKED`):** No `adb` device connected for on-device LiteRT benchmarking, MapLibre rendering, or field drive trials.

# 12 — Next Development Phase

---

## Prioritized Action Plan

1. **Re-export & Verify `tcn_speed_change_v1_dyn_int8.tflite` (Python 3.11/3.12 Export Env):**
   - Run `ml/requirements-export.txt` + `ml/scripts/export/train_and_export_kitti.py` against the 100 Hz KITTI OXTS dataset, verify hashes with `verify_model_artifact.py`, and run `ml/tests/export/test_kitti_gate.py`.
2. **Consolidate & Wire LiteRT Into `TripMotion` Behind `PerDeviceAssistancePolicy`:**
   - Unify `LiteRtMotionModelRuntime` / `GoogleLiteRtBackend` / `MotionModelRuntime` into one canonical runtime, wire `MotionWindowAdapter` into `TripMotion` on a background thread, keep `sigma_mps` isolated (`sigmaCalibratedForFusion = false`), and update `check_baseline.py` only after model qualification.
3. **Provision Cloudflare R2 & Publish Signed Regional Packs:**
   - Build real `.mbtiles` + `graph.json` packs with `tools/pack-builder/osm_region.py`, upload with `cdn_pack_updater.py --upload r2`, update `all_india_regions.json` with real hashes/sizes/URLs, and verify with `verify_cdn_distribution.py --check-live`.
4. **Wire `RegionLifecycleManager` & Run Physical Android Device QA:**
   - Expose pack status/update/deletion in `MainActivity`, then run `adb` instrumentation tests, airplane-mode MapLibre checks, and mounted-car field acceptance trials.

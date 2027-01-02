# Regional Pack Builder Validation

**Branch:** `feat/offline-map-r2-distribution`  
**Date:** 2027-01-02

---

## 1. Enhancements Verified

- Updated [cdn_pack_updater.py](../../../tools/pack-builder/cdn_pack_updater.py) so `package_region_pack()` validates:
  - Non-empty `tiles.mbtiles` and valid JSON `graph.json` with non-empty `nodes` (and non-empty `edges` when `require_non_empty_edges=True`).
  - Region ID and version consistency between `graph.json` metadata and packaging arguments.
- Embedded a deterministic `manifest.json` + `ATTRIBUTION.txt` inside packaged `.zip` archives with:
  - `schema_version`, `region_id`, `region_name`, `version`, `map_file` (`tiles.mbtiles`), `routing_file` (`graph.json`), `file_sizes`, `sha256` (per-file digests), `build_timestamp`, `attribution`, and `minimum_app_version`.
- Added unit test `test_package_embeds_complete_manifest_and_rejects_mismatched_or_empty_graph` in [test_pack_builder.py](../../../tools/pack-builder/test_pack_builder.py).

## 2. Test Evidence

- `python3 -m unittest discover -s tools/pack-builder -v`: **10/10 passed in 0.071s**.
- `.venv/bin/ruff check .`: **All checks passed (0 errors)**.

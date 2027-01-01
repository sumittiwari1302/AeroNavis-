# Regional Pack Builder Validation

**Date:** 2027-01-02  
**Location:** `tools/pack-builder/`

---

## 1. Implemented Capabilities

| Capability | File | Status |
| --- | --- | --- |
| Deterministic regional pack & HMAC/RSA manifest | [pack_builder.py](../../../tools/pack-builder/pack_builder.py) | **Implemented** / **Unit-tested** |
| OSM `.osm.pbf` extraction, MBTiles & car graph export | [osm_region.py](../../../tools/pack-builder/osm_region.py), [osm_checks.py](../../../tools/pack-builder/osm_checks.py) | **Implemented** / **Unit-tested** |
| Routing validation against offline graph | [routing_validation.py](../../../tools/pack-builder/routing_validation.py) | **Implemented** / **Unit-tested** |
| Versioned zip packaging, SHA-256, R2/S3 upload & `all_india_regions.json` update | [cdn_pack_updater.py](../../../tools/pack-builder/cdn_pack_updater.py) | **Implemented** / **Unit-tested** |
| Catalog & live HTTP/SHA-256 distribution verifier | [verify_cdn_distribution.py](../../../tools/pack-builder/verify_cdn_distribution.py) | **Implemented** / **Unit-tested** |

## 2. Verification Results

- `python3 -m unittest discover -s tools/pack-builder -v`: **9 passed** (`test_pack_builder.py`: 7 passed; `test_cdn_distribution.py`: 2 passed).
- `.venv/bin/ruff check .`: **All checks passed!** (`0` errors; `test_pack_builder.py` `I001` import-sorting resolved).
- Real OSM `.osm.pbf` regional pack build & R2 upload: **Blocked** (no `.osm.pbf` extracts or R2 credentials on host).

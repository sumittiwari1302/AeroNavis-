# 09 — Test Results and CI Status

---

## 1. Local Verification Runs (on `audit/post-impl-verification`)

| Suite / Command | Result | Notes |
| --- | --- | --- |
| `.venv/bin/ruff check .` | **PASS** (`0` errors) | Re-verified before and after edits |
| `python3 -m unittest discover -s tools/pack-builder -v` | **PASS** (`9/9` in `0.063s`) | Covers packaging, SHA-256, dry-run, CDN verification |
| `python3 tools/pack-builder/verify_cdn_distribution.py` | **PASS** (metadata only) | `region_count: 11`, `all_metadata_valid: true`, `live_checked: false` |
| `PYTHONPATH=. .venv/bin/python android/app/motion/adapter/verify_parity.py` | **PASS** | `encoded=[12, 0, 98, 0, 0, 0]`, `decoded=[2.4000000000000004, 0.35000000000000003]` |
| `.venv/bin/python -m pytest ml/tests -q --ignore=ml/tests/export/test_kitti_gate.py` | **PASS** (`95 passed, 1 skipped, 20 subtests` in `0.88s`) | Skips `test_end_to_end_real_litert_export_and_gate` (no TF/LiteRT) |
| `PYTHONPATH=. .venv/bin/python -m unittest discover -s ml/tests -v` | **80 tests: 1 env error, 1 skipped** | `export.test_kitti_gate` fails with `No module named 'tensorflow'` on Python 3.14 `.venv` |
| `./gradlew testDebugUnitTest` (local) | **BLOCKED** | Host cannot download `gradle-9.1.0-all.zip` offline; verified via GitHub Actions CI |

## 2. GitHub Actions CI Status on `develop`

- **Python quality / regression (`5318674...`, PR `#209` merge):** **PASS** (`1m5s`)
- **Documentation Checks (`5318674...`, PR `#209` merge):** **PASS** (`9s`)
- **Android (`5318605...`, PR `#208` merge):** **PASS** (`4m51s`); PR `#209` merge run (`5318674...`) was in progress (`4m13s` elapsed) at inspection time; the audit PR will trigger fresh CI for our edits.

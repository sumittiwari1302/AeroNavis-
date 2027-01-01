# Python Test Environment Remediation

**Date:** 2027-01-01  
**Environment:** `/Users/khushishah/AeroNavis-/.venv` (Python `3.14.6`, isolated; global Python untouched)

---

## 1. Remediation Applied

- Installed `pytest==9.2.0` into `.venv` only (`iniconfig==2.3.1`, `packaging==26.4`, `pluggy==1.7.0`, `pygments==2.21.1`).
- Prior `ModuleNotFoundError: No module named 'pytest'` errors in `ml/tests/archive/test_pilot_timing.py` and `ml/tests/data/test_sampling_integrity.py` are **resolved**.

## 2. Test Results After Remediation

| Command | Passed | Skipped | Env Errors | Code Failures |
| --- | ---: | ---: | ---: | ---: |
| `.venv/bin/pytest ml/tests/archive/test_pilot_timing.py ml/tests/data/test_sampling_integrity.py -v` | **17** | 0 | 0 | 0 |
| `.venv/bin/pytest ml/tests -q --ignore=ml/tests/export/test_kitti_gate.py` | **92** (+20 subtests) | 1 | 0 | 0 |
| `PYTHONPATH=. .venv/bin/python -m unittest discover -s ml/tests -v` | **75** | 1 | 1 | 0 |

## 3. Classification of Non-Passing Items

- **Actual application test failures:** **0**
- **Skipped (1):** `test_end_to_end_real_litert_export_and_gate` — *Optional real LiteRT conversion check requires `tensorflow` and `ai-edge-litert`*.
- **Environment dependency error (1):** `ml/tests/export/test_kitti_gate.py` — `ModuleNotFoundError: No module named 'tensorflow'` (expected on Python 3.14 `.venv`; requires the separate Python 3.11/3.12 export environment in `ml/requirements-export.txt`).

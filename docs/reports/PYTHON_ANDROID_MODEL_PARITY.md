# Python / Android Model Parity Report

**Date:** 2027-01-01  
**Status:** **`PARTIALLY VERIFIED` (Contract/Codec Parity Verified; Live `.tflite` Inference Parity Blocked)**

---

## 1. Summary of Checks

| Check | Result | Category |
| --- | --- | --- |
| `android/app/motion/adapter/verify_parity.py` vs `docs/contracts/motion/golden_vectors.json` | **PASS** (`encoded=[12, 0, 98, 0, 0, 0]`, `decoded=[2.4000000000000004, 0.35000000000000003]`) | **Verified by automated test** |
| `MotionWindowAdapter.kt` channel order, 100 Hz grid, and normalization (`(x - mean) / std`) | Matches `PREPROCESSING_AND_MODEL_CONTRACT.md` (`[1, 200, 6]` vehicle FLU) | **Inferred from code inspection** |
| Live Python `ai-edge-litert` vs Android `Interpreter` parity on `tcn_speed_change_v1_dyn_int8.tflite` | Not run (`tcn_speed_change_v1_dyn_int8.tflite`, `ai-edge-litert`, and Android LiteRT runtime missing) | **Blocked** |
| Android `MotionWindowAdapterTest` via `./gradlew testDebugUnitTest` | Local Gradle wrapper timed out fetching `gradle-9.1.0-all.zip` | **Blocked** |

---

## 2. Verification Details

### Verified Contract & Quantization Codec Parity
Command run:
```sh
PYTHONPATH=. .venv/bin/python android/app/motion/adapter/verify_parity.py
```
Observed output:
```text
Android-Python golden parity VERIFIED: encoded=[12, 0, 98, 0, 0, 0], decoded=[2.4000000000000004, 0.35000000000000003]
```

### Live Model Inference Parity (Pending)
To establish numerical parity for `tcn_speed_change_v1_dyn_int8.tflite`:
1. Export/restore `artifacts/models/tcn_speed_change_v1_dyn_int8.tflite` (`01f5d797...`) and run it on deterministic `[1, 200, 6]` Float32 windows from `ml/tests/` in Python (`ai-edge-litert`).
2. Feed the identical Float32 `[1, 200, 6]` windows into the Android LiteRT `Interpreter` and assert `|android_dv - python_dv| <= 1e-4` m/s and `|android_sigma - python_sigma| <= 1e-4` m/s.

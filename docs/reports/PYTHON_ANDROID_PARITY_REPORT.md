# Python–Android Numerical Parity Report

**Date:** 2027-01-01  
**Status:** **`PARTIALLY VERIFIED` (Codec/Contract Parity Verified; Live `.tflite` Parity Blocked)**

---

## 1. Automated Codec & Preprocessing Parity

- Executed `PYTHONPATH=. .venv/bin/python android/app/motion/adapter/verify_parity.py`:
  - **Result:** `Android-Python golden parity VERIFIED: encoded=[12, 0, 98, 0, 0, 0], decoded=[2.4000000000000004, 0.35000000000000003]`
- Channel order (`accel_x_mps2`, `accel_y_mps2`, `accel_z_mps2`, `gyro_x_rads`, `gyro_y_rads`, `gyro_z_rads`), 100 Hz grid (`10_000_000L` ns), and Float32 normalization match `ml/configs/export_litert_v1.json`.

## 2. Live `.tflite` Inference Parity (Blocked)

Live numerical parity (`|android_dv - python_dv| <= 1e-4`, `|android_sigma - python_sigma| <= 1e-4`) between Python `ai-edge-litert` and `GoogleLiteRtBackend` is **blocked** until `tcn_speed_change_v1_dyn_int8.tflite` and the Python 3.11/3.12 export environment are available.

# Dynamic-Range INT8 Model Recovery Report

**Date:** 2027-01-01  
**Branch:** `feat/dynamic-range-litert-inference`  
**Final Status:** **`MODEL TRAINING OR EXPORT BLOCKED`**

---

## 1. Artifact Search & Provenance Findings

- **Target Artifact:** `artifacts/models/tcn_speed_change_v1_dyn_int8.tflite` (reported SHA-256: `01f5d797cd398656b0f2052641a457251986461e83f2aa3869a77078879f822a`)
- **Bundled Android Asset:** `android/app/src/main/assets/models/tcn_speed_change_v1_dyn_int8.tflite`
- **Observed State:** Neither `.tflite` file exists in `/Users/khushishah/AeroNavis-` (`.gitignore` excludes `*.tflite`, `*.pt`, `*.pth`, `*.ckpt`, `ml/outputs/`, `ml/checkpoints/`).
- **Existing Metadata Preserved:** [tcn_speed_change_v1_int8.meta.json](../../artifacts/models/tcn_speed_change_v1_int8.meta.json) (`quantization: "int8"`, `sha256: "144838ad2995b1ed3ab05dceb935058b17bc1b12923b86394704281b93a2a71c"`, `size_bytes: 8744`).

## 2. Re-Export & Training Feasibility

- `ml/requirements-export.txt` requires Python 3.11/3.12 with `tensorflow>=2.18.0,<2.20.0` and `ai-edge-litert>=1.0.0`.
- Neither Python 3.11/3.12, `tensorflow`, `ai-edge-litert`, trained checkpoints, nor the external 100 Hz KITTI OXTS dataset is present on this host.
- Therefore, reproducible re-export and retraining are **blocked** on this machine. No placeholder `.tflite` or fabricated metrics were generated.

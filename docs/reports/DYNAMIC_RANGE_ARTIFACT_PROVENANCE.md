# Dynamic-Range INT8 Artifact Provenance

**Date:** 2027-01-01  
**Target Artifact:** `artifacts/models/tcn_speed_change_v1_dyn_int8.tflite`  
**Bundled Asset:** `android/app/src/main/assets/models/tcn_speed_change_v1_dyn_int8.tflite`  
**Reported SHA-256:** `01f5d797cd398656b0f2052641a457251986461e83f2aa3869a77078879f822a`  
**Status:** **`ARTIFACT NOT FOUND — RE-EXPORT REQUIRED`**

---

## 1. Verified Evidence

- `artifacts/models/tcn_speed_change_v1_dyn_int8.tflite` does **not** exist in `/Users/khushishah/AeroNavis-`.
- `android/app/src/main/assets/models/tcn_speed_change_v1_dyn_int8.tflite` does **not** exist in `/Users/khushishah/AeroNavis-`.
- `/Users/tiwarisumitmanoj/Aero` does **not** exist on this host (`No such file or directory`).
- Only `artifacts/models/tcn_speed_change_v1_int8.meta.json` (`quantization: "int8"`, `sha256: "144838ad2995b1ed3ab05dceb935058b17bc1b12923b86394704281b93a2a71c"`, `size_bytes: 8744`) is present in `artifacts/models/`.
- Neither `ml/checkpoints/` nor `ml/outputs/` exists in `/Users/khushishah/AeroNavis-`.

## 2. Code-Inspection Findings

- `.gitignore` excludes `*.tflite`, `*.pt`, `*.pth`, `*.ckpt`, `ml/outputs/`, and `ml/checkpoints/`, so exported model binaries and training checkpoints are not tracked in Git across separate developer machines.
- `ml/requirements-export.txt` specifies an isolated Python 3.11 environment (`numpy>=1.26.0,<2.1.0`, `tensorflow>=2.18.0,<2.20.0`, `ai-edge-litert>=1.0.0`) for TensorFlow / LiteRT conversion.

## 3. Unresolved Blockers

- Re-export cannot be executed locally on this host because Python 3.11/3.12, `tensorflow`, `ai-edge-litert`, trained checkpoints, and the external 100 Hz KITTI OXTS dataset are not present here.
- Existing Full INT8 metadata ([tcn_speed_change_v1_int8.meta.json](../../artifacts/models/tcn_speed_change_v1_int8.meta.json)) was preserved untouched.
- Added [verify_model_artifact.py](../../ml/scripts/export/verify_model_artifact.py) and [test_verify_model_artifact.py](../../ml/tests/export/test_verify_model_artifact.py) so any recovered or re-exported `.tflite` binary can be verified against its expected SHA-256 and Android asset copy without fabricating placeholders.

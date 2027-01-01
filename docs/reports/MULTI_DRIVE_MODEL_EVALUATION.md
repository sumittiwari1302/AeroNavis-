# Multi-Drive Model Evaluation

**Date:** 2027-01-01  
**Status:** **`BLOCKED` for 100 Hz Multi-Drive KITTI Comparison; `VERIFIED` for Supplementary 10 Hz IO-VNBD Baseline**

---

## 1. Current 100 Hz KITTI Evidence (`artifacts/models/tcn_speed_change_v1_int8.meta.json`)

| Metric | Observed Value | Category |
| --- | --- | --- |
| Held-out drive | 1 drive (`2011_09_28_drive_0001_extract`, `48` windows) | **Inferred from code inspection** (`tcn_speed_change_v1_int8.meta.json`) |
| Full INT8 held-out MAE | `1.1118 m/s` | **Inferred from code inspection** |
| Zero-change baseline MAE | `1.7606 m/s` | **Inferred from code inspection** |
| Dynamic-Range INT8 vs Float32 vs Full INT8 across additional 100 Hz held-out drives | Not run (external 100 Hz KITTI OXTS dataset & `.tflite` binaries absent locally) | **Blocked** |

> **Generalization Guard:** 48 windows from a single KITTI drive is insufficient to claim broad vehicle or road-condition generalization.

---

## 2. Supplementary 10 Hz IO-VNBD Evaluation (Isolated from 100 Hz Model)

Using 4 real IO-VNBD `S-Dataset` smartphone drives stored outside Git in `/tmp/aeronavis_data/iovnbd/` (`S-S1.csv`, `S-S2.csv`, `S-S3a.csv`, `S-S3b.csv`), evaluated strictly with `[1, 20, 6]` (2.0 s @ 10 Hz) windows and complete drive-level splits (`assert_not_100hz_tcn()` enforced):

| Split / Drive | Rate (Hz) | Windows | MAE (m/s) | RMSE (m/s) | Category |
| --- | ---: | ---: | ---: | ---: | --- |
| `train` (2 drives) / `val` (1 drive) | 10.0 | 12,498 | — | — | **Verified by automated test** |
| `test` (`S-S1`) | 10.0 | 5,173 | `0.1091` | `0.3516` | **Verified by automated test** |

*Note:* 10 Hz IO-VNBD metrics are **never** fed into or substituted for the 100 Hz `tcn_speed_change_v1` evaluation.

# Repository Checkout Reconciliation

**Date:** 2027-01-01  
**Current Checkout:** `/Users/khushishah/AeroNavis-`  
**Previously Reported Checkout:** `/Users/tiwarisumitmanoj/Aero`

---

## 1. Verified Git Metadata (`/Users/khushishah/AeroNavis-`)

| Field | Observed Value | Category |
| --- | --- | --- |
| Current branch | `docs/dyn-int8-qualification-reports` | **Verified** |
| HEAD commit | `aea3985` (`docs(reports): add Dynamic-Range INT8 Android runtime qualification reports`) | **Verified** |
| Base `origin/develop` | `495bb3d` (`Merge pull request #203 from sumittiwari1302/feat/kitti-int8-256win-calibration`) | **Verified** |
| Remote `origin` | `https://github.com/sumittiwari1302/AeroNavis-.git` | **Verified** |

## 2. Cross-Checkout File Search

| Target | Present in `/Users/khushishah/AeroNavis-`? | Present at `/Users/tiwarisumitmanoj/Aero`? |
| --- | --- | --- |
| `tcn_speed_change_v1_dyn_int8.tflite` | No | Host path inaccessible (`No such file or directory`) |
| `DYNAMIC_RANGE_INT8_DEPLOYMENT_REPORT.md` | No | Host path inaccessible |
| `MODEL_VARIANT_COMPARISON.md` | No | Host path inaccessible |
| `ANDROID_DYNAMIC_RANGE_RUNTIME_VALIDATION.md` | No | Host path inaccessible |
| `MODEL_DEPLOYMENT_QUALIFICATION.md` | No | Host path inaccessible |

## 3. Conclusion

`/Users/tiwarisumitmanoj/Aero` is a separate checkout on `@sumittiwari1302`'s machine containing untracked/gitignored `.tflite` artifacts and uncommitted/local report files that were never pushed to `origin/develop` (`495bb3d`). No assumption of workspace equivalence is valid until those artifacts/reports are shared or exported in an isolated Python 3.11/3.12 environment.

# 01 — Repository and PR Reconciliation

**Base Reference:** `origin/develop` at `4fd2cb2` (`Merge pull request #209 from sumittiwari1302/feat/ml-navigation-end-to-end-integration`)  
**Audit Branch:** `audit/post-impl-verification`

---

## 1. Merged Pull Requests Verified on `origin/develop`

| PR | Branch | Title | Merged At (UTC) |
| --- | --- | --- | --- |
| `#209` | `feat/ml-navigation-end-to-end-integration` | `feat(ml): integrate LiteRT inference with Android navigation` | `2027-01-01T19:18:29Z` |
| `#208` | `feat/offline-map-routing-distribution` | `feat(maps): complete offline regional pack distribution` | `2027-01-01T19:12:46Z` |
| `#207` | `fix/ruff-lint-develop` | `fix(lint): resolve repo-wide ruff errors on develop` | `2027-01-01T18:21:27Z` |
| `#206` | `feat/dynamic-range-litert-inference` | `feat(ml): implement Dynamic-Range INT8 LiteRT inference` | `2027-01-01T18:49:18Z` |
| `#205` | `feat/dyn-int8-recovery-and-readiness` | `docs(ml): Dynamic-Range INT8 artifact recovery and Android readiness` | `2027-01-01T18:49:45Z` |
| `#204` | `docs/dyn-int8-qualification-reports` | Documentation qualification reports | `2027-01-01T17:30:24Z` |
| `#203` | `feat/kitti-int8-256win-calibration` | KITTI INT8 256-window calibration | `2027-01-01T17:19:44Z` |
| `#202` | `feat/pack-builder-cdn-updater` | Pack-builder & CDN manifest updater | `2027-01-01T17:17:41Z` |

## 2. PR #209 Diff Inspection (`4fd2cb2`)

`git show --stat 4fd2cb2` confirmed PR #209 modified 3 files (+117 insertions):
- `android/app/build.gradle.kts` (+1): Added `implementation("com.google.ai.edge.litert:litert:1.0.1")` (creating a duplicate of the existing line added by `#206`).
- `android/app/src/main/kotlin/org/aeronavis/app/motion/adapter/LiteRtMotionModelRuntime.kt` (+94): Added `LiteRtMotionModelRuntime`, `LiteRtRuntimeState`, and `MotionInferenceResult`.
- `android/app/src/test/kotlin/org/aeronavis/app/motion/adapter/LiteRtMotionModelRuntimeTest.kt` (+22): Added unit tests for uninitialized fail-closed behavior and `sigmaCalibratedForFusion = false`.

## 3. Checkout Integrity

- No destructive Git commands were run.
- `artifacts/models/` contains only `tcn_speed_change_v1_int8.meta.json`.
- `android/app/src/main/assets/models/` does not exist in the repository checkout.
- `docs/reports/master-audit/` does not exist on `origin/develop`; reports reside directly under `docs/reports/` and `docs/reports/offline-maps/`.

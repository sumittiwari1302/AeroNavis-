# Offline Map and Routing Validation

**Branch:** `feat/offline-map-r2-distribution`  
**Date:** 2027-01-02

---

## 1. Offline Rendering vs. Offline Routing Separation

- **Offline Map Rendering:** [OfflineMap.kt](../../../android/app/src/main/kotlin/org/aeronavis/app/OfflineMap.kt) configures MapLibre with an exclusive `OkHttpClient` interceptor that serves `.mbtiles` vector tiles locally via `OfflineTiles` (`BundledSQLiteDriver`) and rejects any external host (`External map resource blocked`). When `mbtilesPath == null`, it falls back cleanly without crashing.
- **Offline Car Routing & Search:** [IndiaRegionRouterBridge.kt](../../../android/app/src/main/kotlin/org/aeronavis/app/IndiaRegionRouterBridge.kt) converts `LoadedRegionPack` into `LocalCarRouter` (preserving `carAllowed`, one-way edges, and `bannedTurns`) and `LocalDiagram`; [LocalSearch.kt](../../../android/core/maps/search/src/main/kotlin/org/aeronavis/maps/search/LocalSearch.kt) provides offline normalized place search with coverage-polygon checks.

## 2. Device E2E Status

- **Software & Unit Tests:** Verified in `:feature:region-manager`, `:core:maps:router`, `:core:maps:search`, and `:app` unit test suites (executed via GitHub Actions `Android` CI).
- **Physical Android Device E2E (`BLOCKED`):** No `adb` device is connected on this host to run airplane-mode MapLibre rendering and app-restart UI verification.

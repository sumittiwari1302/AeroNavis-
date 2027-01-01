# 05 — Offline Map and Routing Verification

---

## 1. Implemented Components

| Component | Source File | Observed Behaviour | Status |
| --- | --- | --- | --- |
| Local car router | `android/core/maps/router/...` | Directed graph routing with `carAllowed` and `bannedTurns` | `PASS` |
| Router bridge | `IndiaRegionRouterBridge.kt` | Converts `LoadedRegionPack` into `LocalCarRouter` + `LocalDiagram`; blocks starter fixtures unless explicitly enabled | `PASS` |
| Tile reader | `android/feature/region-manager/.../OfflineTiles.kt` | Reads `.mbtiles` via `BundledSQLiteDriver` | `PASS` |
| MapLibre renderer | `OfflineMap.kt` | Uses exclusive `OkHttpClient` interceptor on `https://tiles.invalid/$digest/{z}/{x}/{y}`; blocks all external network map requests | `PASS` |
| App wiring | `MainActivity.kt` | Wires `IndiaRegionController` search, region selection, local ZIP import (`OpenDocument`), and `RegionRoute` | `PASS` |
| Pack lifecycle manager | `RegionLifecycleStatus.kt` | Implements `NOT_DOWNLOADED`, `DOWNLOADING`, `INSTALLED`, `UPDATE_AVAILABLE`, `CORRUPTED`, `INCOMPATIBLE` and deletion | `PARTIAL` (not yet wired into `MainActivity.kt` / `IndiaRegionController.kt`) |

## 2. Offline Guarantees & Limitations

- `OfflineMap.kt` blocks external map tile requests by design (`External map resource blocked` for any host other than `tiles.invalid`).
- When `mbtilesPath == null`, `MainActivity.kt` displays `"routing graph only · offline tiles missing"` and `OfflineMap.kt` renders its fallback composable cleanly.
- Physical device MapLibre rendering and airplane-mode verification remain `BLOCKED` (no `adb` device connected).

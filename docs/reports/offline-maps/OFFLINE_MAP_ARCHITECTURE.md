# Offline Map & Routing Architecture

**Date:** 2027-01-02  
**Branch:** `feat/offline-map-routing-distribution`

---

## 1. Module Inventory

| Module | Location | Responsibility | Status |
| --- | --- | --- | --- |
| Map Renderer | `android/core/maps/renderer/` | MapLibre style, glyph inventory (`NotoSans`, `NotoSansDevanagari`), offline viewport config | **Implemented** / **Unit-tested** |
| Offline Car Router | `android/core/maps/router/` | `LocalCarRouter` (Dijkstra, one-way edges, turn bans, atomic request cancellation) | **Implemented** / **Unit-tested** |
| Local Search | `android/core/maps/search/` | `LocalSearch` & `SearchSession` (NFKC normalization, `name:en`/`name:hi`, polygon containment) | **Implemented** / **Unit-tested** |
| Region Storage | `android/core/storage/regions/` | Room-backed `RegionRepository`, pinned `RegionLease`, atomic version activation | **Implemented** / **Unit-tested** |
| Transfer & Verifier | `android/core/storage/transfer/` | `RegionTransfer`, `PackVerifier`, bounded staging, resume checkpoints | **Implemented** / **Unit-tested** |
| Region Manager | `android/feature/region-manager/` | `AllIndiaCatalog`, `IndiaPackService`, `RegionLifecycleManager`, `RegionManager`, `RegionScreen` | **Implemented** / **Unit-tested** |
| App Coordinator | `android/app/` | `IndiaRegionController` (RSA SPKI verification), `IndiaRegionRouterBridge`, `OfflineMap` | **Implemented** / **Unit-tested** |
| Pack Builder & CDN | `tools/pack-builder/` | `pack_builder.py`, `osm_region.py`, `cdn_pack_updater.py`, `verify_cdn_distribution.py` | **Implemented** / **Unit-tested** |

## 2. End-to-End Flow

```text
tools/pack-builder/ (osm_region.py -> pack_builder.py -> cdn_pack_updater.py)
  └─▶ Cloudflare R2 / HTTPS CDN (regions/{region_id}/{version}/...) [LIVE HOSTING BLOCKED]
        └─▶ AllIndiaCatalog.kt (all_india_regions.json metadata)
              └─▶ IndiaRegionController -> IndiaPackService (SHA-256 + RSA + bounded ZIP + atomic move)
                    ├─▶ MapLibreRegionViewport (tiles.mbtiles via BundledSQLiteDriver)
                    ├─▶ IndiaRegionRouterBridge -> LocalCarRouter (graph.json)
                    └─▶ LocalSearch / SearchSession (names.json)
```

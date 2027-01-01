# Offline Routing, Search & Attribution Validation

**Date:** 2027-01-02  
**Status:** **Unit-Tested Offline (macOS sandbox-exec); Physical Device & Live R2 Packs Pending**

---

## 1. Offline Routing & Search

- **Offline Car Routing (`LocalCarRouter`):** Enforces one-way edges, banned turns, and atomic request cancellation (`IndiaRegionRouterBridge.kt`, `IndiaRegionIntegrationTest.kt`). Zero silent online routing fallback.
- **Local Place Search (`LocalSearch` / `SearchSession`):** Offline NFKC normalization, English/Hindi aliases, and polygon containment (`:core:maps:search`).
- **Missing / Corrupted / Incompatible Packs:** `RegionLifecycleManager` and `IndiaPackService` fail closed (`NOT_DOWNLOADED`, `CORRUPTED`, `INCOMPATIBLE`) without falling back to synthetic fixtures in production.

## 2. Data Attribution & Licensing

- **OpenStreetMap Contributors (ODbL 1.0):** Required attribution for vector tiles and road graphs; included in [attribution.txt](../../../android/feature/summary/src/main/resources/notices/attribution.txt) and [OFFLINE_NOTICES_AND_ATTRIBUTIONS.md](../../release/OFFLINE_NOTICES_AND_ATTRIBUTIONS.md).
- **MapLibre Native (BSD-2-Clause), GraphHopper (Apache-2.0), AndroidX Room & SQLite (Apache-2.0), AeroNavis (MIT):** Documented in bundled offline notice resources.
- **Commercial Redistribution:** Not claimed; operator legal sign-off remains tracked in [PUBLICATION_BLOCKERS.md](../../release/PUBLICATION_BLOCKERS.md).

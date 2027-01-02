# Android Regional Pack Download Manager

**Branch:** `feat/offline-map-r2-distribution`  
**Date:** 2027-01-02

---

## 1. Implemented Capabilities

- **Catalog Discovery:** [AllIndiaCatalog.kt](../../../android/feature/region-manager/src/main/kotlin/org/aeronavis/regions/AllIndiaCatalog.kt) parses 11 regions from `all_india_regions.json` with search and ID lookup.
- **Download, Progress, Cancellation & Storage Checks:** Updated [IndiaPackService.kt](../../../android/feature/region-manager/src/main/kotlin/org/aeronavis/regions/IndiaPackService.kt) (`downloadPackToFile` and `downloadAndInstallRegion`) with:
  - Usable disk space checks (`Files.getFileStore(...).usableSpace`) before writing/extracting.
  - Streaming progress callbacks (`onProgress(bytesRead, totalBytes)`).
  - Cooperative cancellation (`isCancelled`) deleting `.part-*` temp files on cancel/error.
  - SHA-256 verification, bounded ZIP extraction, and atomic directory activation with rollback.
- **Resumable / Signed Transfers:** `RegionManager.kt` + `RegionTransfer.kt` handle pause/resume (`Phase.PAUSED` on interruption), retry, duplicate prevention, and RSA manifest verification.
- **Controller Lifecycle & Deletion:** Updated [IndiaRegionController.kt](../../../android/app/src/main/kotlin/org/aeronavis/app/IndiaRegionController.kt) with `inspectRegionStatus`, `deleteRegion` (resetting `Ready` state to `Idle`), and `cancelSelection`.
- **Unit Tests Added:** `downloadReportsProgressAndCleansUpWhenCancelled` in [AllIndiaCatalogTest.kt](../../../android/feature/region-manager/src/test/kotlin/org/aeronavis/regions/AllIndiaCatalogTest.kt) and `controllerInspectsStatusCancelsAndDeletesInstalledRegion` in [IndiaRegionIntegrationTest.kt](../../../android/app/src/test/kotlin/org/aeronavis/app/IndiaRegionIntegrationTest.kt).

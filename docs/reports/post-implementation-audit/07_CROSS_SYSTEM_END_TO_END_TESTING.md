# 07 — Cross-System End-to-End Testing

---

## 1. Cross-System Matrix

| Cross-System Path | Verified Behaviour | Status |
| --- | --- | --- |
| Offline Pack → `IndiaRegionRouterBridge` → `TripCoordinator` → `OfflineMap` | `MainActivity` loads/imports verified regional pack, builds `LocalCarRouter` + `TripMap`, and starts `TripService` | `PASS` (code + unit tests) / `BLOCKED` (device) |
| `TripService` → `TripMotion` → `TripEstimatorOwner` → `TripCoordinator` | Baseline GNSS + IMU + Car NHC fusion drives guidance and voice output | `PASS` (code + unit tests) / `BLOCKED` (device) |
| `TripMotion` → `MotionWindowAdapter` → `LiteRtMotionModelRuntime` | Not connected in `TripMotion.kt` or `TripService.kt`; `.tflite` binary missing | `NOT IMPLEMENTED` / `BLOCKED` |
| `IndiaRegionController` → Live R2 CDN → `IndiaPackService` | Blocked by placeholder CDN URLs/hashes and missing R2 bucket | `BLOCKED` |

## 2. Summary

Offline maps, local car routing, and baseline GNSS/IMU sensor fusion are integrated together in `:app`, whereas the LiteRT ML inference path and live Cloudflare R2 pack distribution remain disconnected/blocked.

# 08 — Security, Privacy, and Licensing

---

## 1. Security & Integrity Controls Verified

- **APK Baseline Gate ([check_baseline.py](../../../android/app/release/check_baseline.py)):** Enforces `debuggable=false`, `allowBackup=false`, `usesCleartextTraffic=false`, exact permission set, `TripService` `exported=false` (`foregroundServiceType=0x00000008`), offline font inventory SHA-256 verification, and blocks unapproved `.tflite` / `TFL3` assets.
- **Publisher Signature Anchor ([IndiaRegionController.kt](../../../android/app/src/main/kotlin/org/aeronavis/app/IndiaRegionController.kt)):** `IndiaPublisher` verifies `SHA256withRSA` against `BuildConfig.INDIA_PUBLISHER_SPKI` (fails closed when blank).
- **Offline Map Network Isolation ([OfflineMap.kt](../../../android/app/src/main/kotlin/org/aeronavis/app/OfflineMap.kt)):** `localClient` rejects any URL host other than `tiles.invalid` without invoking `chain.proceed`.
- **Credential Hygiene:** No R2/S3 credentials committed in Git (`tools/pack-builder/.env.example` contains placeholders only).

## 2. Licensing & Compliance

- **Font Licenses:** `NotoSans-OFL.txt` and `NotoSansDevanagari-OFL.txt` are verified by `check_baseline.py`.
- **OSM / ODbL Redistribution:** Legal/policy sign-off for ODbL 1.0 regional pack redistribution remains **BLOCKED** pending maintainer approval.

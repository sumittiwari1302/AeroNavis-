# 06 — Regional Pack Distribution Verification

---

## 1. Catalog & Pack-Builder Tooling

- **Catalog:** [all_india_regions.json](../../../android/feature/region-manager/src/main/resources/all_india_regions.json) defines 11 Indian regions (9 cities + 2 states: Pune, Mumbai, Delhi NCR, Bengaluru, Hyderabad, Chennai, Kolkata, Ahmedabad, Jaipur, Maharashtra, Karnataka).
- **Pack Builder & CDN Updater:** `tools/pack-builder/` provides `pack_builder.py`, `osm_region.py`, `osm_checks.py`, `routing_validation.py`, `cdn_pack_updater.py`, `verify_cdn_distribution.py`, and `.env.example`.
- **Unit Tests:** `python3 -m unittest discover -s tools/pack-builder -v` passed **9/9 tests in 0.063s**.
- **Metadata Check:** `python3 tools/pack-builder/verify_cdn_distribution.py` returned `{"region_count": 11, "all_metadata_valid": true, "live_checked": false, "all_live_verified": false}`.

## 2. Live Hosting & Security Blockers

- **Placeholder Hashes & URLs:** [all_india_regions.json](../../../android/feature/region-manager/src/main/resources/all_india_regions.json) still contains placeholder `sha256` values (e.g., `...01`, `...0202`, `...030303`) and placeholder `https://cdn.aeronavis.org/regions/india/v1/...` URLs.
- **No Cloud Credentials / Tools:** No Cloudflare R2 / AWS S3 credentials or `wrangler` / `aws` / `rclone` CLIs exist on this host.
- **APK Security Policy:** `MainActivity.kt` enables `allowNetworkDownload = BuildConfig.DEBUG && BuildConfig.LAB_CATALOG.isEmpty()`, and `IndiaPublisher` requires a valid RSA SPKI key (`INDIA_PUBLISHER_SPKI`) to verify signed manifests.
- **Status:** `PARTIAL` (tooling complete) / `BLOCKED` (live R2 hosting & `--check-live` verification).

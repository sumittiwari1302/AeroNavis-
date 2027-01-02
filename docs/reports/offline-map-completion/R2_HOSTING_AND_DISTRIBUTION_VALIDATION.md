# R2 Hosting and Distribution Validation

**Branch:** `feat/offline-map-r2-distribution`  
**Date:** 2027-01-02  
**Live R2 Status:** **`BLOCKED` (No Cloudflare R2 Credentials or Upload CLIs on Host)**

---

## 1. Metadata & Tooling Verification

- `python3 tools/pack-builder/verify_cdn_distribution.py`: **PASS (metadata only)** — `{"region_count": 11, "all_metadata_valid": true, "live_checked": false, "all_live_verified": false}`.
- `test_cdn_distribution.py`: Verifies mocked live HTTP `200`, `Content-Length`, and SHA-256 verification as well as HTTP/hash mismatch rejection.

## 2. Live Deployment Blockers

- `wrangler`, `aws`, and `rclone` are not installed on this host, and no `CLOUDFLARE_*` / `AWS_*` credentials are configured.
- Consequently, [all_india_regions.json](../../../android/feature/region-manager/src/main/resources/all_india_regions.json) still holds placeholder SHA-256 values and `cdn.aeronavis.org` URLs, and `--check-live` HTTP verification could not be executed against a live bucket.

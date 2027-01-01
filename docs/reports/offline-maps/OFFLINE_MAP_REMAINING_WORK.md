# Offline Map Remaining Work & Blockers

**Date:** 2027-01-02

---

## Outstanding Blockers

1. **Cloudflare R2 Hosting (`BLOCKED`):** Provision a public read-only R2 bucket, configure `CLOUDFLARE_*` secrets in `.env` (never in Git/APK), build regional `.mbtiles` + `graph.json` from `.osm.pbf` via `osm_region.py`, upload with `cdn_pack_updater.py --upload r2`, and verify with `verify_cdn_distribution.py --check-live`.
2. **Physical Android Device Testing (`BLOCKED`):** Connect an API 29+ device (`adb devices -l`) to verify airplane-mode MapLibre rendering, on-device download/resume/storage deletion, and app restart persistence.
3. **Legal & Attribution Sign-Off (`BLOCKED`):** Complete maintainer/policy sign-off for ODbL 1.0 pack redistribution before public APK release.

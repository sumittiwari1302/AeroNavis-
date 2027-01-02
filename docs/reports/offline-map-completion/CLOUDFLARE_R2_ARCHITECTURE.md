# Cloudflare R2 Distribution Architecture

**Branch:** `feat/offline-map-r2-distribution`  
**Date:** 2027-01-02

---

## 1. Architecture & Object Naming

- **Versioned Object Key Convention:** `regions/{region_id}/{version}/{region_id}-{version}.zip` (supported via `object_prefix_template` in [cdn_pack_updater.py](../../../tools/pack-builder/cdn_pack_updater.py)).
- **Public Read-Only Delivery:** Served over HTTPS via a Cloudflare R2 custom domain (`https://cdn.aeronavis.org`) with [r2_cors_policy.json](../../../tools/pack-builder/r2_cors_policy.json) allowing `GET`, `HEAD`, and `Range` requests.
- **Credential Isolation:** Write credentials (`CLOUDFLARE_ACCOUNT_ID`, `CLOUDFLARE_R2_BUCKET`, `CLOUDFLARE_R2_ACCESS_KEY_ID`, `CLOUDFLARE_R2_SECRET_ACCESS_KEY`) are read strictly from environment variables (see [.env.example](../../../tools/pack-builder/.env.example)) and never committed to Git or Android source.
- **Deployment & Rollback Guide:** Documented in [CLOUDFLARE_R2_DEPLOYMENT.md](../../../tools/pack-builder/CLOUDFLARE_R2_DEPLOYMENT.md).

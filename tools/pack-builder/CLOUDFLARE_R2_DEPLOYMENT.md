# Cloudflare R2 Regional Pack Deployment & Rollback

## 1. Versioned Object Naming Convention

Regional pack archives and manifests use immutable versioned keys:

```text
regions/{region_id}/{version}/{region_id}-{version}.zip
```

Example:
`regions/in-mh-pune-v1/2026.12.01/in-mh-pune-v1-2026.12.01.zip`

## 2. Bucket & Public Delivery Setup

1. Create a Cloudflare R2 bucket (e.g. `aeronavis-offline-regions`) with **public read-only** access via a custom HTTPS domain (`https://cdn.aeronavis.org`) or R2 public dev URL.
2. Apply [r2_cors_policy.json](r2_cors_policy.json) so `GET`, `HEAD`, and `Range` requests work cleanly.
3. Copy `.env.example` to `.env` (never commit `.env`) and export:
   - `CLOUDFLARE_ACCOUNT_ID`
   - `CLOUDFLARE_R2_BUCKET`
   - `CLOUDFLARE_R2_ACCESS_KEY_ID`
   - `CLOUDFLARE_R2_SECRET_ACCESS_KEY`
4. Keep **zero** R2 write credentials in Android source code or Git.

## 3. Packaging, Upload & Catalog Update

```bash
python3 tools/pack-builder/cdn_pack_updater.py \
  --input-root /path/to/built_regions \
  --output-dir /tmp/aeronavis-dist \
  --version 2027.01.02 \
  --cdn-base-url https://cdn.aeronavis.org \
  --upload r2
```

Then verify live HTTPS `200`, `Content-Length`, and SHA-256 checksums:

```bash
python3 tools/pack-builder/verify_cdn_distribution.py --check-live
```

## 4. Versioned Rollback Procedure

Because every version is stored under an immutable `regions/{region_id}/{version}/` key:
1. Revert the affected entry in `android/feature/region-manager/src/main/resources/all_india_regions.json` to the prior `version`, `sha256`, `archive_bytes`, and `download_url`.
2. Re-run `python3 tools/pack-builder/verify_cdn_distribution.py --check-live` to confirm the previous artifact is still live and checksum-valid.
3. Ship the catalog update without deleting prior objects until active app versions have migrated.

# 11 — Remaining External and Physical Blockers

1. **Cloudflare R2 `.mbtiles` Hosting:**
   - Missing `CLOUDFLARE_*`/`R2_*` credentials and source `.mbtiles` extracts on this host.
   - Once provided, run `tools/pack-builder/` to upload packs and update `all_india_regions.json` with live URLs and SHA-256 checksums.
2. **Physical Mounted-Car Field Trials (`#59`):**
   - Record `PILOT-PENDING-01`, `PILOT-PENDING-02`, and `PILOT-PENDING-03`.
   - Run physical Android device latency benchmarking.
   - Perform independent `sigma_mps` calibration on held-out vehicle drives before enabling ML uncertainty in production fusion covariance.

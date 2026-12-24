# Data placement and ownership

Requirements come from the [PRD](../../PRD.md), [trip flow](../../APP_FLOW.md) and [storage plan](../../BACKEND_DATABASE_SCHEMA.md). No endpoint currently receives user records. Local storage is authoritative. Downloads distribute shared artifacts in one direction.

| Data type | Local storage | Cloud storage | Sync required | Sensitivity | Reason and owner |
|---|---|---|---|---|---|
| Google identity, email, profile, device associations | None | None | No | Restricted | No login-dependent capability. No password, profile or device tracking tables. |
| Start, destination, instructions, progress and live position | Trip memory | None | No | Restricted | Service owns active guidance. Clear on stop and require revalidation after restart. |
| Saved places, route history and route preferences | No persistent feature | None | No | Restricted | A destination pin is a transient route input. No approved favorites or coordinate history. |
| Summary times, durations, distances, bounds | Memory by default, Room only on opt-in | None | No | Sensitive | History repository can delete summaries independently of map removal. |
| History preference and policy revision | Singleton Room row | None | No | Sensitive | Serialize consent and writes together. Web cookies remain separate. |
| IMU, raw GNSS, diagnostics, calibration, mount quality and pose | Bounded volatile buffers | None | No | Restricted | Recompute on restart. No durable assumption that a mount stayed fixed. |
| Research samples and reference labels | Separately encrypted files under consent | No automatic upload | No | Restricted | Research recorder requires explicit export, named access and an expiry date. |
| Pack catalog, source dates, relative paths, digests and transfer offsets | Room | Static signed public manifest only | No | Sensitive locally | The installed region can reveal travel. Store no bearer URLs. |
| Vector assets, graphs, credits and local search index | Immutable private region files | Approved licensed static origin | Download or import only | License-controlled | Map repository pins an entire version and checks integrity before activation. |
| Model version, digest, compatibility, scale, format and weights | Bundled manifest and artifact if promoted | None for MVP | No | Integrity critical | ML runtime rejects incompatible artifacts and falls back to baseline. |
| Dataset splits, experiments, seeds, config, checkpoints | Private research workspace, redacted reports in Git | None mandated | No | Restricted until reviewed | Keep large or identifying files outside repository and app database. |
| Session tokens, sync queue and conflict metadata | None | None | No | Restricted | Introduce only with an approved account feature. |

## Repository interfaces

- Region repository verifies and stages immutable files, then changes the active version. A session gets a pinned reader. Search, route calculation and drawing share that reader.
- Transfer repository checkpoints durable bytes after the file flush. On restart compare the validator and observed length before resuming. Reject a changed origin version.
- History repository owns both preference changes and eligible end-of-trip writes. Pass the consent generation observed at trip start. A stale job cannot recreate cleared history.
- The service owns ephemeral state. Publish UI updates without waiting for a database transaction. A summary failure must never stop resource cleanup.

[Lifecycle and deletion](DATA_LIFECYCLE.md) · [Reference schema](DATABASE_SCHEMA.md) · [Security controls](../security/DATA_SECURITY.md)

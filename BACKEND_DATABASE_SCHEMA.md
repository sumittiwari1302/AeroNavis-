# AeroNavis | Offline storage and service boundaries

## Provisioning

No account or navigation server is required. A distribution pipeline prepares regional data outside the phone. Use licensed OSM extracts to generate version-matched vector tiles, style, fonts, glyphs, sprites, local name index, routing graph, car profile, maneuver resources and attribution. Test local scripts and missing glyphs. A raw .osm.pbf is build input. An MBTiles file alone supplies neither routing nor guaranteed renderer support.

Publish immutable archives and signed manifests over HTTPS. Include region ID, actual coverage polygon, source date, schema and graph versions, minimum app version, release sequence, compressed and expanded sizes, file digests, credits and test fixtures. Keep the signing key outside clients. Bundle trusted verification keys with a rotation plan.

1. Check compatibility, free space for staging plus current version, signature and release sequence. Resume only against the same archive version.
2. Bound extracted sizes, reject escaping paths and verify each digest. Smoke-test labels, search and a restricted-turn route offline.
3. Move the verified directory into immutable storage then transact the active pointer. Pin current trips to one version. Retain the previous known-good version until successful reopening.
4. On restart reconcile orphan staging directories and broken pointers. Roll back locally on failed activation. Defer deletion of in-use files. Show source age offline without a mandatory online check.

## Room schema proposal

Read the [database decision](docs/architecture/DATABASE_ARCHITECTURE.md), [v1 schema and constraints](docs/database/DATABASE_SCHEMA.md) and [lifecycle](docs/database/DATA_LIFECYCLE.md) together. The table below summarizes the contract. The portable SQLite reference is separate from the future Android Room implementation. All tables carry created_at_ms and updated_at_ms.

| Entity | Fields and invariants |
|---|---|
| region_version | Composite key (region_id, version), release_seq, coverage_path, source_date, bytes, manifest_digest, graph_format, relative_path, state, verified_at_ms. Only verified versions eligible. |
| active_region | region_id primary key, version, max_release_seq. Composite foreign key to region_version. One active snapshot per region. |
| transfer | transfer_id primary key, region_id, version, bytes_received, expected_bytes, validator, state, error_code. No credentials in persisted URLs. |
| navigation_session | Random session_id primary key, mode, start_utc_ms, elapsed_ms, tracked_m, estimated_m, unknown_ms, outage_ms, nullable max_bound_m, end_reason, consent_generation, expires_at_ms. Estimated metres are a subset of tracked metres. |
| privacy_preferences | Local singleton, history_enabled, policy_version, generation. No global identifier. Web consent is separate. |

Compute intervals using monotonic time. Unknown time and outage can overlap. Never convert an unknown bound to zero. Summaries must remain readable after map deletion. Store large assets in app-private files with backup exclusions. Test Room migrations, interrupted writes, simultaneous route reads and disk-full failure.

## Data minimization

Proposed default is session-only history. Opt-in history expires after 30 days with immediate user deletion available. Keep routes and live samples in memory. Exclude sensitive files from backups, logs, analytics and crash attachments. Research recording needs separate informed consent, encrypted local storage, named access, a defined deletion date and explicit export. Do not describe location traces as anonymous.

A future FastAPI/PostgreSQL service could expose GET /v1/models/latest for signed compatible artifacts and POST /v1/telemetry/session for separately consented coarse diagnostics. Require schema allowlists, rate limits, retention and deletion controls before enabling either. No client secret can authenticate a distributed app. A future website contact endpoint is independent of these APIs. See [web data controls](UI_UX_DESIGN_BRIEF.md).

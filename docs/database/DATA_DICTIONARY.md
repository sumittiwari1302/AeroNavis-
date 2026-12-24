# SQLite field dictionary

All fields are required unless marked optional. TEXT identifiers are opaque, case-sensitive and nonempty by contract. UTC instants use INTEGER epoch milliseconds. Elapsed durations use monotonic time. Each table has **created_at_ms** and **updated_at_ms** INTEGER fields. Preserve creation time, advance update time on mutation and reject reversed ordering. Immutable records use the same creation and update instant. Database write access belongs to the owning repository in the [schema](DATABASE_SCHEMA.md).

| Table | Fields | Type and meaning |
|---|---|---|
| region_version | region_id, version | TEXT logical region and immutable publisher version |
| region_version | release_seq, bytes | INTEGER ordered release and installed byte count, both positive |
| region_version | relative_path, coverage_path | TEXT private root-relative pack directory and pack-relative polygon file. Reject absolute paths, traversal and symlink escapes. |
| region_version | source_date, graph_format, manifest_digest | TEXT ISO calendar date, reader contract and lowercase SHA-256 hex of the signed manifest |
| region_version | state, verified_at_ms | TEXT verified or quarantined, INTEGER last successful verification. A quarantined row retains its previous verification time. |
| active_region | region_id, version | TEXT pair referencing installed data |
| active_region | max_release_seq | INTEGER nondecreasing highest accepted version sequence. Known-good local fallback may point lower. |
| transfer | transfer_id, region_id, version | TEXT random job identifier and intended pack key |
| transfer | bytes_received, expected_bytes | INTEGER durable offset and positive archive length. Offset cannot exceed length. |
| transfer | validator, error_code | Optional TEXT opaque resume validator and sanitized failure category. No raw URLs or server errors. |
| transfer | state | TEXT queued, running, paused, failed or staged. A staged transfer is complete. |
| privacy_preferences | singleton, history_enabled | INTEGER 1 and INTEGER Boolean. Default off. |
| privacy_preferences | policy_version, generation | Positive INTEGER notice revision and nonnegative INTEGER invalidation counter. Changing notice requires renewed consent. |
| navigation_session | session_id, mode, end_reason | TEXT random local key, car and stopped, completed or interrupted |
| navigation_session | start_utc_ms, elapsed_ms | INTEGER start instant and measured trip duration |
| navigation_session | tracked_m, estimated_m | REAL metres, nonnegative. Estimated distance is included in tracked distance. |
| navigation_session | unknown_ms, outage_ms | INTEGER intervals bounded by elapsed_ms. Intervals may overlap. |
| navigation_session | max_bound_m | Optional REAL metres. NULL means unavailable. |
| navigation_session | consent_generation | INTEGER permission generation captured at trip start. Compare against current consent inside the write transaction. |
| navigation_session | expires_at_ms | INTEGER deletion deadline, 30 days after summary creation at trip end. No later save may extend the deadline. |

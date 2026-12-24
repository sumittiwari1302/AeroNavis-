# Local database contract v1

**Proposed target for Android Room.** [schema_v1.sql](schema_v1.sql) is a portable SQLite reference for review. It is neither a generated Room export nor a migration for an existing installation. Android implementation remains open. See the [dictionary](DATA_DICTIONARY.md) and [relationships](ER_DIAGRAM.md).

| Entity | Key and access path | Integrity and ownership |
|---|---|---|
| region_version | Composite PK (region_id, version), unique relative_path and unique (region_id, release_seq) | Region repository inserts only after file checks. Verification precedes selection. Prevent demotion or deletion of a selected version. |
| active_region | region_id PK, composite FK to region_version, restrict delete and update | Region repository switches one pointer per region in a transaction. Keep the highest accepted sequence during a local rollback. |
| transfer | transfer_id PK, unique (region_id, version), index (state, updated_at_ms) | Transfer worker retries one staging record per version. No FK to installed data because downloads precede installation. |
| privacy_preferences | Singleton PK fixed at 1 | History repository initializes off. Enable or revoke with a new consent generation. Clearing history advances generation even if consent remains enabled. |
| navigation_session | Random session_id PK, index expires_at_ms | History repository writes only opt-in summaries. No identity, coordinates, pack FK or route. Immutable once saved. |

Enable [foreign keys](https://www.sqlite.org/foreignkeys.html) on every connection. Validate timestamps, finite numeric ranges, relative path containment, manifest authenticity, source compatibility and file contents in the repository. SQL checks do not authenticate data. A verified database flag cannot prove files still exist. Revalidate before pinning. Release sequences are positive and assigned per region by the publisher. A given version cannot be replaced in place.

The reference uses triggers and checks beyond simple Room annotations. In Android specify equivalent behavior for fresh creation and each migration. Verify behavior using actual generated schemas, DAO transactions and device tests. Preserve the schema history in version control. A Room export alone does not exercise triggers.

## Migration and recovery

Start with v1. No deployed user schema exists to migrate. Version the Room database separately from graph format, signed manifest and model input schema. On future changes export the target schema, add an explicit migration or a reviewed automatic migration, retain prior exports and test direct and stepped upgrades with seeded rows. Run foreign key and integrity checks after changes. Test failure before committing. Reject unsupported downgrades. No automatic destructive migration or silent consent reset to enabled.

Keep app-private backups out of platform transfer. On database failure, stop persistent writes, report lost availability, and preserve verified files for independent inspection. Rebuild catalog metadata only from reverified signed manifests with trusted release information. If the trusted sequence floor cannot be recovered, require a trusted current manifest before accepting old imports. Do not resurrect history or infer prior consent. Server-side schemas for an optional account service are scoped [separately](../authentication/GOOGLE_AUTHENTICATION.md).

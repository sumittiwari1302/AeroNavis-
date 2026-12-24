# Database validation and Android handoff

There is no Gradle wrapper, shipped schema, Android runtime or hosted database in this baseline. No API key, Google project, cloud login or third-party package is needed to review the [SQLite reference](../database/schema_v1.sql).

From the repository root, use Python 3 with the standard sqlite3 module.

```sh
python3 -B -m unittest discover -s validation/database -p 'test_*.py' -v
```

Tests create disposable on-disk databases with synthetic records. They do not read device files, connect to accounts, download maps or migrate user data. Never run the reference creation script on an existing database. It is a v1 contract, not a drop-in Room installer.

## Android implementation prerequisites

1. Resolve #8 and approve DB-A in the [issue plan](ISSUE_PROPOSALS.md). Select and pin mutually compatible Android Gradle Plugin, Kotlin, KSP, Room runtime and compiler versions. Verify API 29 and a current device. Do not require an account SDK.
2. Keep one private database instance. Define entity mappings and asynchronous DAO boundaries in android/data/local. Put reviewed migration implementations in android/data/local/src/main and generated JSON exports in android/data/local/schemas. Register schema output in the build. Do not check in DB binaries or personal data.
3. Compare fresh Room creation and upgrade paths with the documented invariants. Explicitly handle triggers or equivalent serialized transactions. Include both fresh and migrated stores in [MigrationTestHelper](https://developer.android.com/training/data-storage/room/migrating-db-versions) tests when v2 exists. Never fabricate an upgrade from a pre-release spec.
4. Test real crash recovery across filesystem and database boundaries, disk exhaustion, concurrent readers, stale saves, time rollback, backup transfer and blocked-network restart. Measure estimator timing during updates. Add verified Gradle commands only when the project exists.

## Release evidence

Record OS, storage mode, release build, DB version, fixture hash, expected result, observed outcome and remaining gaps. Require #55, #57, #58 and #63 evidence. Treat SQLite host checks as an early consistency check. They cannot establish Android compatibility, file integrity, authentication correctness or field accuracy.

## Pull request checklist for storage changes

Use the [pull request template](../../.github/pull_request_template.md). Name the reviewer, link prerequisite issues and identify the affected paths, user-visible behavior and trade-offs. Target `develop` for integration work.

- [ ] Record the commands run, results, unsupported scenarios and remaining risks.
- [ ] Check offline behavior and recovery from interrupted writes or updates.
- [ ] Verify privacy, backup exclusions and credential handling. Redact identifying trip and device data from evidence.
- [ ] Document schema changes, upgrade tests and rollback where applicable.
- [ ] Update related instructions and link follow-up issues.

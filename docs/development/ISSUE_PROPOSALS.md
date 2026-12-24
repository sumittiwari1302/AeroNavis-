# Storage delivery and proposed issues

**Drafts only.** The keys below are local identifiers. No new GitHub number is reserved. Confirm scope, contributors and module registration before publishing. Use the [live backlog](https://github.com/sumittiwari1302/AeroNavis-/issues) and [branch audit](REPOSITORY_AUDIT.md). All estimates use the existing scale.

## Coverage review

The 70 open issues consist of 63 engineering tasks and seven tracking epics. The remaining two GitHub records were PRs. No closed engineering issues were returned. Reviewed all 70 descriptions and assignments. Seven milestones M0 through M6 and 37 labels exist.

- #1..7 cover interfaces, data rights, field protocol and map rights. #8 owns Android build setup and registration. #9..18 cover device, capture, experiments and calibration, including the encrypted recorder in #13.
- #19..30 cover pilot, preprocessing, packs, staging, recovery and estimator work. #23, #24 and #26 already own pack signing, transfer and distribution.
- #31..37 include Room region activation and its failure tests, map readers and independent data. #38..48 cover model work, road choice, thermal safety and estimator integration.
- #49..56 own trips, interface, history records in #52, model decision and settings in #56. #57..63 own privacy audit, benchmarking, qualification and release. #64..70 coordinate these capabilities.
- Preserve those boundaries. No duplicate entity feature, sync worker, identity implementation, remote DB or paid hosting ticket. Architecture and schema research are delivered here. The gaps below concern common infrastructure, independent of each feature owner.

## DB-A | Register the shared Room database and repository interfaces

**Problem and references.** [Storage design](../database/DATABASE_DESIGN.md), FR-004, FR-011, NFR-003. Region and history owners otherwise have no common opener, version authority or consent write boundary.

**Proposed owner** @rudraabhishek-collab, matching #8 and #31. Reviewer @shahkhushi0307. Confirm Android assignment against the roster discrepancy. M1 · 3 points · 12 h. Labels `enhancement`, `module: android`, `priority: critical`, `effort: 3`, `status: blocked`.

**Prerequisites** #6 and #8. Coordinate module registration with #8 before parallel edits. Handoff to #24, #31 and #52. No dependency on an online service.

**Scope** android/data/local and centrally reviewed build registration. Provide the single database provider, version and export configuration, mapping contracts, off-main-thread transaction interface and consent generation guard. Feature owners supply concrete transfer, region and history behavior in their existing paths. One storage integrator registers the corresponding entities as they land. Keep v1 unpublished until the full schema is assembled.

- [ ] On first open the provider initializes exactly one instance, foreign keys are active and history is off.
- [ ] Concurrent acquisition from two repositories uses the same instance. Injected initialization failure leaves the estimator thread unblocked.
- [ ] Compile the API 29 target and record an offline device open and close test with synthetic data.
- [ ] Document the selected stable versions and tested commands in [setup](DATABASE_SETUP.md).

Exclude UI, transfer algorithms, sensor persistence, server accounts and real user data.

## DB-B | Test the complete Room schema and migration chain

**Problem and references.** [Schema contract](../database/DATABASE_SCHEMA.md), FR-004, FR-011, NFR-005. Separate region and history tests cannot prove the combined database retains privacy invariants across versions.

**Proposed owner** @shahkhushi0307, matching #52. Reviewer @sumittiwari1302. M5 · 3 points · 12 h. Labels `type: testing`, `module: android`, `priority: high`, `effort: 3`, `status: blocked`.

**Prerequisites** DB-A, #24, #31 and #52. Deliver before #63. Work alongside #56. Use android/data/local instrumentation tests and exported schema fixtures. Coordinate a separate test job with #8's workflow owner.

- [ ] Compare the final exported schema with [field definitions](../database/DATA_DICTIONARY.md) and check every required index, constraint or equivalent transactional guard.
- [ ] Open a file-backed DB, write linked synthetic rows, interrupt a transaction and reopen. Check both foreign key and integrity reports.
- [ ] Test simultaneous deletion and a late save, expiry, stale transfer state and cross-feature independence after pack removal.
- [ ] Validate clean v1 creation. For every later version run all published upgrade paths in CI. Record absent historical migrations honestly.
- [ ] Document fixture provenance, commands and expected failures in setup.

Exclude production DAO implementation, duplicate region activation tests and speculative v2 migrations.

## SEC-A | Exclude sensitive Android data from backup and device transfer

**Problem and references.** [Security controls](../security/DATA_SECURITY.md), NFR-005. The recorder and summary issues specify exclusions. A shared manifest and cross-version backup policy need one owner.

**Proposed owner** @rudraabhishek-collab, matching #8 and #57. Reviewer @shahkhushi0307. M1 · 2 points · 6 h. Labels `enhancement`, `module: android`, `priority: critical`, `effort: 2`, `status: blocked`.

**Prerequisite** #8. Can proceed beside DB-A once storage paths are agreed. Hand off to #13, #52 and #57. Own android/app manifest and res/xml backup resources in a coordinated PR after #8.

- [ ] Define legacy and current cloud and device transfer exclusions for the database, journals, files, settings and research samples.
- [ ] Inspect the merged manifest and exercise synthetic restore markers on API 29 and a supported API 31+ device. Record unsupported manufacturer behavior.
- [ ] Confirm a restored installation cannot assume consent or silently display historical data.
- [ ] Publish the exclusion matrix and residual risks in data security guidance.

Exclude scanner deployment, cloud services and the final whole-app privacy audit already in #57.

## GOV-A | Align contribution guidance and storage ownership with the default branch

**Problem and references.** [Repository audit](REPOSITORY_AUDIT.md). Conflicting branch instructions, missing verified reviewer information and missing private contact leave contributors uncertain.

**Proposed owner** @sumittiwari1302, listed governance owner. Reviewer @shahkhushi0307. M0 · 2 points · 6 h. Labels `documentation`, `module: infrastructure`, `priority: high`, `effort: 2`, `status: needs-clarification`.

**Prerequisite** Maintainer confirmation of the third reviewer, escalation channel and integration policy. No software dependency. Work in CONTRIBUTING.md, SECURITY.md, CODE_OF_CONDUCT.md and .github/CODEOWNERS. Coordinate metadata with the existing changes in PR 72.

- [ ] Verify identity and review access before adding a handle. Ensure the published private reporting method works without posting sensitive details.
- [ ] Document the confirmed PR base and release path and reconcile guidance with the live issue workflow through a separately approved change.
- [ ] Check issue template label names against live labels, verify paths and run documentation checks. Record tests in the PR.

Exclude permission changes, automatic issue rewrites and unrelated workflow upgrades.

## Proposed dependencies

Arrows identify proposed ordering only. The existing native graph stays unchanged.

```mermaid
flowchart TD
    A["#6 and #8 contracts and shell"] --> B["DB-A shared provider"]
    C["#8 manifest"] --> D["SEC-A backup exclusions"]
    D --> E["#13 recorder"]
    B --> F["#24 transfer then #31 region"]
    B --> G["#52 history"]
    D --> G
    F --> H["DB-B combined schema tests"]
    G --> H
    G --> I["#56 settings then #57 privacy"]
    D --> I
    H --> J["#63 release verification"]
    I --> J
    K["Maintainer confirmation"] --> L["GOV-A branch and ownership"]
```

## Staged roadmap

| Stage | Responsible area and prerequisites | Deliverable and validation | Related work |
|---|---|---|---|
| 1 Audit | Maintainers, repository access | Compare active branches and account for all existing work | GOV-A, #64..70 |
| 2 Research | Storage and security reviewers, audit | Check official product limits, provider requirements and privacy trade-offs | #6, #8 |
| 3 Approval | Maintainers, stated car scope | Approve v1 fields, consent rules, data owners and lack of cloud dependency | DB-A, #31, #52 |
| 4 Layout | Documentation maintainers, reviewed direction | Validate paths and synthetic SQL reference. No application modules yet | GOV-A |
| 5 Local DB | Android storage, #8 and accepted contracts | Verify Room schema, transfer recovery, backup rules and history lifecycle | DB-A, SEC-A, #24, #31, #52 |
| 6 Backend | Conditional service owner, approved account need and budget | Test isolated server permissions, migrations and restore before introducing data | No approved issue. FR-014 separate |
| 7 Google | Conditional identity owner, stage 6 | Verify challenge, issuer, audience, session expiry and guest fallback | No approved issue |
| 8 Accounts | Conditional service owner, stage 7 | Validate minimal identity, cross-tenant denial, deletion and sign-out | No approved issue |
| 9 Sync | Conditional data owner, selected records and consent | Prove duplicate handling, offline retry, conflicts and stale-device deletion | No approved issue |
| 10 Release | Validation owners, stage 5 and any enabled optional stages | Pass offline, privacy, migration, latency and field checks | DB-B, #55, #57..63 |

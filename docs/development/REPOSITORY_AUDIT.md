# Repository and data audit

24 December 2026 · Local base 07ed713 · [origin/main](https://github.com/sumittiwari1302/AeroNavis-/tree/be1a8b8) · [default develop](https://github.com/sumittiwari1302/AeroNavis-/tree/b396ee4)

## Evidence

Both remote product trees contain 31 files before this proposal. They include 17 Markdown files, an MIT license, review configuration and GitHub governance. No shipped Android UI, Kotlin, Gradle, Room, permissions manifest, navigation engine, SDK credentials, Python training files, dataset, backend, cloud provisioning or app tests were present. Local main lacked the two newer governance commits. Preserve their paths when integrating this work. The public repository reports protected main and develop branches. Exact rule enforcement and external review app installation remain unverified.

[PR 71](https://github.com/sumittiwari1302/AeroNavis-/pull/71) merged governance from main into develop. [PR 72](https://github.com/sumittiwari1302/AeroNavis-/pull/72) is an open dependency update targeting four workflow files. No application work was found there. The five checked-in workflows cover contribution checks, documentation, PR metadata, scheduled checks and dependency review. GitHub also lists Dependabot Updates. CODEOWNERS, CodeRabbit, Dependabot and four issue forms plus config exist. No PR template existed despite contribution links. No Android compilation, migration or instrumentation job exists.

## Traceability to the baseline

Status refers to actual execution capability before this change. A specification or open issue is evidence of intent only. Each path below is a delivery target unless marked present. The existing [requirement matrix](../../REQUIREMENT_TRACEABILITY_MATRIX.md) retains every product ID.

| Source | Requirement and dependency | Source or delivery target | Status and evidence |
|---|---|---|---|
| README and DOCUMENTATION_INDEX | Android car scope, offline packs and support limits | Root documentation present | Implemented as documentation. No runtime proof. |
| PRD | FR-001..003 and NFR-006 require capability checks, permission gating and mount alignment | android/sensing, android/app/service, engine/alignment | Planned #9, #11, #17, #18 |
| PRD and APP_FLOW | FR-004..005, NFR-003 require complete local region, restricted routes, manual guest preview and recovery | android/maps, android/ui/preview | Planned #14, #15, #23, #24, #26, #31..35, #45 |
| TRD | FR-006..008, NFR-001..002 require time ordering, local estimation, conditional inference, no per-sample DB waits | engine, android/motion, ml | Planned #12, #16, #25, #27..30, #37..43, #48 |
| SYSTEM_DESIGN | FR-009..010 require road ambiguity, paused guidance, service-owned trip and optional isolated imagery | engine/guidance, android/trip | Planned #34, #44, #46..51. FR-022 unclear until rights review |
| BACKEND_DATABASE_SCHEMA | FR-004, FR-011, NFR-005 require signed files, opt-in history, deletion and local metadata | android/maps/regions, android/history | Partially specified in #31, #52. Shared DB foundation missing |
| UI_UX_DESIGN_BRIEF | FR-011 settings, retention and local notices. FR-023 website form and cookies are separate | android/ui/settings | Planned #56, #57, #62. Web data collection outside MVP |
| RESEARCH_FEASIBILITY_RISKS | SM-1..3, NFR-004 and NFR-005 require consent, independent truth and device evidence | android/research, validation, evidence | Planned #2, #7, #13, #19, #36, #53..55, #58..61 |
| TECH_STACK_DECISION_MATRIX | Room, bundled models, unresolved graph engine and no personal cloud data | packs, ml/export, android/motion/runtime | Planned #5, #14, #23, #40, #41. Engine choice unclear |
| IMPLEMENTATION_PLAN | Pilot first, gate model and release, static distribution | contracts, packs/delivery, android/release | Planned #1..8, #26, #63 |
| REQUIREMENT_TRACEABILITY_MATRIX | FR-012..017 later, FR-018..021 excluded, FR-022..023 separate | No current user API | Planned only for later review. No approved account, saved-place or sync requirement |
| SECURITY | Private disclosure, offline checks, sensitive backup exclusion | SECURITY.md present remotely | Partially implemented policy. Contact and response terms unresolved |
| CONTRIBUTING, SUPPORT and CODE_OF_CONDUCT | Peer review, no identifiable drives, private escalation | Remote governance and forms | Partially implemented. Branch and identity discrepancies below |
| docs/DEVELOPMENT_QUALITY_GUIDE and automation | CI, dependency review and future Android checks | .github/workflows and .coderabbit.yaml | Implemented configuration. Android CI missing pending #8. External integrations unverified |
| Architecture, API and identity documents | No standalone ARCHITECTURE.md, DATABASE_SCHEMA.md or API_DOCUMENTATION.md at baseline. Existing responsibilities split across system and storage docs | New reference documents under docs | Account need unclear. No deployment justified |

## Conflicts and decisions

- The live default and develop contribution guide use issue branches targeting develop, then a reviewed develop-to-main release PR. Older issue instructions and main's guide say main. Prefer the default branch guidance pending maintainer reconciliation. Do not edit the 70 existing issues as part of this review.
- Develop names Rudra Vashishth with a pending handle. Main and the implementation plan name Rudraabhishek Sharma. Do not equate them. Use the verified existing Android issue assignee as a proposed contributor only. Confirm the roster before assigning new work or enabling ownership paths.
- The issue forms request some label names absent from the 37 live labels. Use existing enhancement, documentation and bug. Dependency automation labels also require reconciliation. Keep PR 72 independent.
- A future FastAPI endpoint for models or telemetry is an option under FR-014. A pack server does not require accounts. Never enable Google identity simply because imagery is under study.

## Layout and migration mapping

| Existing path or gap | Action and ownership |
|---|---|
| Root product files and license | Keep every path. Link the detailed contract from the index, matrix and storage overview. Preserve pinned issue URLs. |
| docs/architecture | Decision research and offline sync boundary. Architecture reviewer and Android owner. |
| docs/database | Design, schema, fields, relationships, lifecycle and portable reference. Android storage owner with history reviewer. |
| docs/authentication and docs/security | Optional identity design and safeguards. Security reviewer with maintainers. |
| docs/development | Audit, onboarding, delivery and draft issues. Retain existing quality guide unchanged. Maintainers. |
| .github | Add the referenced PR template. Leave existing issue forms, CI, Dependabot and CODEOWNERS in place. |
| validation/database | Synthetic host checks owned by the validation reviewer. No production data. |

Future paths below are reserved by responsibility. Create only when delivering real code.

```text
contracts/       sensors, navigation (Sumit), motion (Khushi), trip (Android owner)
android/
  app/           entry, service, permissions, registration and backup policy (Android owner)
  data/local/    Room database, migrations, schema exports and DAO bindings (storage owner)
  history/       opt-in history and deletion repository (Khushi)
  maps/          region and transfer repositories, search, renderer (Android owner), router (Sumit)
  sensing/       capture and ordered events (Sumit), thermal health (Android owner)
  trip/          estimator (Sumit) and orchestration (Android owner)
  motion/        inference runtime (Android owner) and adapter (Khushi)
  research/      consented recorder (Khushi)
  ui/            map and driving screens (Android owner), settings and diagnostics (Khushi)
  release/       local notices and final verification (Android owner)
engine/          alignment, filter, matching, guidance and limits (Sumit with Khushi on covariance)
ml/              data, models, experiments (Khushi), synchronization, windows and export (Android owner)
packs/           versioned build (Khushi) and delivery checks (Android owner)
experiments/     routing feasibility (Khushi) and rendering evaluation (Android owner)
evidence/        redacted pilot and holdout reports (Khushi)
validation/      replay and field (Sumit), qualification (Khushi), device checks (Android owner)
```

No Android identity module or backend is created. On account approval, reserve android/auth for Credential Manager, backend/app for routes, verification, schemas, authorization, services and data access, backend/migrations for PostgreSQL and backend/tests for isolated integration tests. App Room migrations stay under android/data/local. App tests live with each module. Never mix cloud migrations with schema exports.

See the [delivery plan and issue proposals](ISSUE_PROPOSALS.md).

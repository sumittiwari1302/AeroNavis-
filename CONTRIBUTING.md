# Contributing to AeroNavis

## 1. Welcome to AeroNavis

Welcome to **AeroNavis** — an offline-first, AI-assisted Android car navigation project designed to improve positioning reliability when satellite (GNSS/GPS) signals degrade or become unavailable (for example, beneath flyovers or inside tunnels).

AeroNavis is currently in its **planning and architecture stage (Revision 2 — documentation only)**. Application code, model training pipelines, and automated test suites are being prepared according to the specifications in [docs/DOCUMENTATION_INDEX.md](docs/DOCUMENTATION_INDEX.md).

Why your contributions matter:
- Reliable offline navigation and honest uncertainty reporting require careful engineering across mobile, sensor fusion, mapping, machine learning, and documentation.
- **Beginners and first-time open-source contributors are warmly welcome.** You do not need to be an expert in every part of the stack—focused improvements to documentation, tests, tooling, UI, or individual modules are all valuable.

---

## 2. Ways to Contribute

You do not need to understand the entire repository before contributing. Choose tasks that match your interests and experience:

| Area | Examples of how you can help |
|---|---|
| **Android & Kotlin** | Jetpack Compose UI screens, Room local storage, foreground location service, permissions handling, thermal/battery diagnostics |
| **UI/UX & Accessibility** | Material 3 layouts, WCAG 2.2 AA contrast & TalkBack support, portrait/landscape responsiveness, offline state clarity |
| **Sensors & Navigation Math** | `SensorManager` / `LocationManager` timestamping, stationary & in-motion alignment, 15-DOF error-state EKF, innovation gating, road ambiguity checks |
| **AI/ML Research & Data** | PyTorch TCN experiments, LiteRT (float & INT8) benchmarking, dataset splitting/leakage checks, evaluation metrics |
| **Offline Mapping & Routing** | MapLibre Native integration, OSM region pack verification, GraphHopper / Valhalla benchmarking |
| **Backend & Static Distribution** | Signed region pack manifests, future FastAPI/PostgreSQL endpoints (`/v1/models/latest`, `/v1/telemetry/session`), public website checks |
| **Testing & QA** | Unit tests, trace replay validation, blocked-network walkthroughs, device capability reports |
| **Documentation & Technical Review** | Setup guides, architecture clarifications, requirement traceability, typo and link fixes |

---

## 3. Before You Start

Before writing code or opening a pull request:

1. Read [README.md](README.md) and [docs/DOCUMENTATION_INDEX.md](docs/DOCUMENTATION_INDEX.md).
2. Read the specification relevant to your area (for example, [docs/PRD.md](docs/PRD.md), [docs/TRD.md](docs/TRD.md), [docs/SYSTEM_DESIGN.md](docs/SYSTEM_DESIGN.md), [docs/UI_UX_DESIGN_BRIEF.md](docs/UI_UX_DESIGN_BRIEF.md), or [docs/RESEARCH_FEASIBILITY_RISKS.md](docs/RESEARCH_FEASIBILITY_RISKS.md)).
3. Search existing GitHub Issues and Pull Requests to make sure the work is not already in progress.
4. Read the full issue description and any linked requirements (such as `FR-*`, `NFR-*`, `SM-*`, or `WEB-*` IDs).
5. Ask questions in the issue comments if any requirement or acceptance criterion is unclear.
6. **Get maintainer approval before starting large, cross-module, or architectural changes.**

### Types of Tasks

- **Bug**: Unexpected behavior, crash, incorrect calculation, or specification mismatch.
- **Feature**: New user-facing capability or module implementation aligned with [docs/PRD.md](docs/PRD.md) and [docs/IMPLEMENTATION_PLAN.md](docs/IMPLEMENTATION_PLAN.md).
- **Documentation**: Improving guides, architecture docs, comments, or fixing broken links.
- **Research**: Feasibility studies, engine benchmarks, dataset analysis, or model comparisons (documented without unsupported accuracy claims).
- **Refactoring**: Improving internal structure or readability without changing external behavior.
- **Testing**: Adding unit, integration, replay, or device validation tests.

---

## 4. Finding an Issue

AeroNavis uses the following GitHub labels to organize issues across milestones (`M0`–`M6`):

- **Experience level**: `good first issue`, `help wanted`
- **Type**: `enhancement`, `bug`, `documentation`, `type: research`, `type: testing`, `type: refactor`, `type: integration`, `accessibility`
- **Module**: `module: android`, `module: ui-ux`, `module: sensors`, `module: sensor-fusion`, `module: navigation`, `module: maps`, `module: ai-ml`, `module: dataset`, `module: backend`, `module: infrastructure`
- **Priority**: `priority: critical`, `priority: high`, `priority: medium`, `priority: low`
- **Status & Effort**: `status: ready`, `status: blocked`, `status: needs-review`, `status: needs-clarification`, `status: integration`, `effort: 1`, `effort: 2`, `effort: 3`, `effort: 5`

See [docs/REPOSITORY_STRUCTURE.md](docs/REPOSITORY_STRUCTURE.md) for how module labels map to code directories.

### Issue Assignment Etiquette

- **Commenting on an issue does not automatically assign it to you.**
- Ask to be assigned in a brief comment (for example: *"I would like to work on this. Could you please assign it to me?"*) and wait for a maintainer to assign the issue to avoid duplicate work.
- If you get blocked or can no longer work on an assigned issue, leave a comment early so maintainers can help or reassign it.
- If requirements are ambiguous, ask for clarification on the issue before writing code.

---

## 5. Development Environment Setup

> **Note on Repository Status:** AeroNavis is currently a documentation-only repository. Source directories, build manifests (`build.gradle.kts`, `pyproject.toml`, etc.), and automated test suites have not been committed yet.

> **MAINTAINER ACTION REQUIRED:** Once the initial codebases are committed, update each section below with verified tool versions, exact build/test commands, and any required configuration steps.

### Prerequisites (Planned Stack)

- **Git** and a GitHub account.
- **Android / Kotlin** *(pending initial Android project commit)*:
  - Target minimum SDK proposed in [docs/PRD.md](docs/PRD.md): Android API 29.
  - Planned stack: Kotlin, Jetpack Compose, Material 3, Coroutines, MVVM, Room, MapLibre Native.
  - **Setup, build, and test commands:** *MAINTAINER ACTION REQUIRED — add exact `./gradlew` commands once the Android project is initialized.*
- **Python / AI/ML** *(pending initial ML workspace commit)*:
  - Planned stack: Python, PyTorch, LiteRT (CPU float & INT8 export/benchmarking).
  - **Setup, environment, and test commands:** *MAINTAINER ACTION REQUIRED — add Python version, dependency manifest (`pyproject.toml` / `requirements.txt`), and test/evaluation commands once committed.*
- **Offline Mapping & Routing** *(engine selection open in [docs/TECH_STACK_DECISION_MATRIX.md](docs/TECH_STACK_DECISION_MATRIX.md))*:
  - Evaluating pinned GraphHopper reader vs. native engine (e.g., Valhalla) with prebuilt regional OSM packs.
  - **Pack build and fixture test commands:** *MAINTAINER ACTION REQUIRED — add once the engine and pack scripts are committed.*
- **Backend / Static Web** *(planned / future scope)*:
  - Static signed pack distribution over HTTPS; future FastAPI/PostgreSQL APIs and static public pages.
  - **Setup and test commands:** *MAINTAINER ACTION REQUIRED — add once backend/web directories are created.*
- **Documentation**:
  - Any text editor or IDE with Markdown preview.
  - Never include real secrets, API keys, tokens, or private credentials in any configuration file or documentation.

---

## 6. Branching Strategy

AeroNavis uses a **`develop`-first branching model** with a strictly protected `main` branch:

- **`main`**: Production/release-ready branch. **No one (including maintainers) may push directly to `main`.** Changes reach `main` only through reviewed pull requests from `develop`.
- **`develop`**: Active integration branch. All feature, bug-fix, documentation, testing, and refactoring branches must be created from the latest `develop` and merged back into `develop` via pull requests.

Always create a new branch from the latest `develop` before making changes:

```bash
git checkout develop
git pull origin develop
git checkout -b <prefix>/issue-<number>-<short-description>
```

### Branch Naming Conventions

| Type | Pattern | Example |
|---|---|---|
| Feature | `feature/issue-<number>-<short-description>` | `feature/issue-24-imu-interface` |
| Bug fix | `fix/issue-<number>-<short-description>` | `fix/issue-31-timestamp-validation` |
| Documentation | `docs/issue-<number>-<short-description>` | `docs/issue-45-setup-guide` |
| Testing | `test/issue-<number>-<short-description>` | `test/issue-51-model-inference` |
| Refactoring | `refactor/issue-<number>-<short-description>` | `refactor/issue-58-filter-state` |

---

## 7. Commit Message Convention

Use clear, descriptive commit messages following Conventional Commits style:

- `feat: add sensor capability detection` — new feature or capability
- `fix: handle invalid IMU timestamps` — bug fix
- `docs: improve Android setup guide` — documentation-only changes
- `test: add preprocessing validation tests` — adding or updating tests
- `refactor: separate navigation state models` — code restructuring without behavior change
- `chore: update project configuration` — build, CI, or maintenance tasks

Optional module scopes are encouraged, for example: `feat(android): ...`, `fix(ml): ...`, `docs(security): ...`.

---

## 8. Pull Request Process

1. **Select an issue** and wait for assignment or maintainer approval when required.
2. **Fork** the repository (if you are an external contributor) and clone your fork locally.
3. **Create a branch** from the latest `develop` using the naming convention above.
4. **Make focused changes** addressing only the linked issue.
5. **Follow coding standards** and project architecture rules.
6. **Add or update tests** appropriate to your change.
7. **Run relevant local checks** (and record app, model, pack, graph, and test versions when applicable).
8. **Update documentation** if behavior, interfaces, or setup steps changed.
9. **Commit your changes** with clear messages.
10. **Push your branch** to your fork/remote.
11. **Open a Pull Request** against `develop` using [`.github/pull_request_template.md`](.github/pull_request_template.md).
12. **Respond to review feedback**, resolve requested changes, and wait for maintainer approval and merge.

---

## 9. Pull Request Size and Scope

Keep pull requests **focused, small, and easy to review**:
- Solve one issue (or one closely related group of tasks) per PR.
- Avoid very large PRs; if a task is big, coordinate with maintainers to split it into smaller, sequential PRs.
- Do **not** include unrelated code edits, repository-wide reformatting, unrequested dependency upgrades, or unapproved changes to shared interfaces.

---

## 10. Testing Requirements

Run and report only the checks relevant to your change:

- **Android**: Build validation, unit tests, and relevant UI/integration or blocked-network checks. Retain release-build device results alongside automated checks where applicable (see [docs/IMPLEMENTATION_PLAN.md](docs/IMPLEMENTATION_PLAN.md)).
- **AI/ML**: Data validation, split/leakage checks, reproducibility details, evaluation metrics (median, p95, RMSE, 95% confidence intervals per [docs/RESEARCH_FEASIBILITY_RISKS.md](docs/RESEARCH_FEASIBILITY_RISKS.md)), model input/output compatibility, and latency/size reporting (`NFR-002`: p95 ≤ 15 ms).
- **Navigation & Sensors**: Sensor rate/timestamp ordering, coordinate frame and covariance checks, filter tests, and GNSS outage/recovery replay tests.
- **Backend / Web**: API/schema validation, input validation, privacy/consent checks, and accessibility/responsive checks ([docs/UI_UX_DESIGN_BRIEF.md](docs/UI_UX_DESIGN_BRIEF.md)).
- **Documentation**: Valid Markdown formatting, accurate setup instructions, and working internal links.

---

## 11. Code Quality Standards

- **Readability & Naming**: Use clear, domain-accurate names (for example, explicit units like `_ms`, `_m`, `_rad` or documented conventions from [docs/TRD.md](docs/TRD.md)).
- **Modularity**: Keep functions focused and separate UI, estimator, routing, and storage responsibilities ([docs/SYSTEM_DESIGN.md](docs/SYSTEM_DESIGN.md)).
- **Error Handling & Fail-Closed Behavior**: Never silently ignore invalid timestamps, non-finite states, corrupt packs, or missing permissions. Fail closed on non-finite estimator states.
- **Comments & Documentation**: Document *why* non-obvious decisions, coordinate transforms, or thresholds exist; keep existing docstrings/comments intact.
- **Security & Privacy**: Never log or persist sensitive coordinates, credentials, or unconsented telemetry.

---

## 12. AI/ML Contribution Rules

Contributors working on datasets, training, or on-device models must follow these rules:

- **Dataset Licensing & Attribution**: Document the exact dataset source, license, and usage terms. Never upload restricted or unlicensed datasets.
- **No Large Raw Datasets or Secrets**: Never commit large raw datasets, private recordings, or API credentials to Git.
- **Reproducibility**: Document training configurations, random seeds, software versions, and preprocessing steps.
- **Strict Data Separation**: Split datasets by drive, driver, route, and device *before* windowing ([docs/RESEARCH_FEASIBILITY_RISKS.md](docs/RESEARCH_FEASIBILITY_RISKS.md)). Keep calibration and final held-out evaluation strictly separate.
- **Honest Reporting**: Do not make unsupported accuracy claims. Report paired comparisons against the frozen baseline, including failed conditions and device tiers.
- **On-Device Compatibility**: Report model input/output schemas, model size, initialization cost, and p95 latency for both float and quantized (INT8) LiteRT exports.
- **Model Artifacts**: Only commit or host trained model files according to project policy and maintainer approval.

---

## 13. Privacy and Safety

AeroNavis handles location and motion data, and drivers may rely on clear uncertainty feedback:

- **Never commit real user location recordings, personally identifiable data, device identifiers, API keys, or private credentials** to the repository, issues, or PRs.
- **Never attach identifiable raw drives to public GitHub issues** ([docs/IMPLEMENTATION_PLAN.md](docs/IMPLEMENTATION_PLAN.md)).
- **Never describe location traces as anonymous.** Research recordings require separate informed consent, encrypted local storage, named access, a defined deletion date, and explicit export ([docs/BACKEND_DATABASE_SCHEMA.md](docs/BACKEND_DATABASE_SCHEMA.md)).
- **No unsupported safety or accuracy claims**: Never claim guaranteed position, lane, floor, or tunnel exit accuracy, and never suppress uncertainty or pause behavior outside validated conditions ([docs/PRD.md](docs/PRD.md)).

---

## 14. Documentation Contributions

Documentation improvements are one of the best ways to make your first contribution:
- Clarifying [README.md](README.md) or setup instructions.
- Fixing broken links or typos across planning docs.
- Improving architecture explanations, troubleshooting notes, or research references.
- Ensuring documentation stays consistent with [docs/REQUIREMENT_TRACEABILITY_MATRIX.md](docs/REQUIREMENT_TRACEABILITY_MATRIX.md).

---

## 15. Review and Merge Policy

- **Reviewers**: Contributions are reviewed by the core maintainers (**Sumit Tiwari** `@sumittiwari1302`, **Khushi Shah** `@shahkhushi0307`, and **Rudra Vashishth**) or designated module owners.
- **Requirements**:
  - **No direct pushes to `main` are permitted for anyone** (including maintainers/admins). All work lands on `develop` via pull request first, and `main` is updated only via reviewed pull requests from `develop`.
  - At least one peer review approval is required before merging into `develop` or `main` ([docs/IMPLEMENTATION_PLAN.md](docs/IMPLEMENTATION_PLAN.md)).
  - Link each change to a requirement/issue and relevant test evidence.
  - All applicable automated checks must pass, and any requested changes must be resolved.
- **Merge Authority**: Maintainers hold merge authority to `develop` and `main` (via pull requests only).
- **Review Timeline**: *MAINTAINER ACTION REQUIRED — maintainers may optionally define a target review response window.*

---

## 16. Community Support

If you have questions, need help setting up, or want to discuss an idea:
- Check existing GitHub Issues and [docs/DOCUMENTATION_INDEX.md](docs/DOCUMENTATION_INDEX.md) first.
- Open a comment on the relevant GitHub Issue, or use GitHub Discussions once enabled by maintainers.
- See [SUPPORT.md](SUPPORT.md) for more details.

Thank you for helping make AeroNavis more reliable, transparent, and accessible!

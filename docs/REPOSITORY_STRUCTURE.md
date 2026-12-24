# AeroNavis Repository Structure & Module Boundaries

> **Status:** AeroNavis is currently in **M0 (Pilot decisions and shared contracts)**. Application directories (`android/`, `ml/`, `datasets/`, `tools/`) will be created as M0/M1 issues are implemented. Do not create empty placeholder folders ahead of implementation.

## 1. Current Root Layout (Documentation & Governance)

- **Specifications (root)**: `PRD.md`, `TRD.md`, `SYSTEM_DESIGN.md`, `APP_FLOW.md`, `BACKEND_DATABASE_SCHEMA.md`, `IMPLEMENTATION_PLAN.md`, `RESEARCH_FEASIBILITY_RISKS.md`, `TECH_STACK_DECISION_MATRIX.md`, `REQUIREMENT_TRACEABILITY_MATRIX.md`, `UI_UX_DESIGN_BRIEF.md`, `DOCUMENTATION_INDEX.md`.
  - Kept at root to preserve existing links in all 70 GitHub issues and `scheduled-quality-checks.yml`.
- **Open-Source Governance**: `README.md`, `CONTRIBUTING.md`, `CODE_OF_CONDUCT.md`, `SECURITY.md`, `SUPPORT.md`, `LICENSE`.
- **Guides**: `docs/DEVELOPMENT_QUALITY_GUIDE.md`, `docs/REPOSITORY_STRUCTURE.md`.
- **Automation & Hygiene**: `.github/`, `.coderabbit.yaml`, `.gitignore`, `.editorconfig`.

## 2. Target Implementation Layout (To Be Created During M1+)

```text
AeroNavis/
├── .github/                  # Issue forms, PR template, CODEOWNERS, Dependabot, Actions
├── docs/                     # Developer guides, quality architecture, structure docs
├── android/                  # Android multi-module Gradle project (Kotlin, Compose, Room, MapLibre)
│   ├── app/                  # Application entry point, DI wiring, foreground service, navigation
│   ├── core/
│   │   ├── sensors/          # SensorManager, LocationManager, timestamp ordering, capability checks
│   │   ├── fusion/           # 15-DOF error-state EKF, alignment, Mahalanobis gating, car constraints
│   │   ├── navigation/       # Road matching, outage/pause policy, guidance state machine
│   │   ├── maps/             # MapLibre rendering, local search, offline routing engine adapter
│   │   ├── storage/          # Room database, pack verification, atomic snapshot activation
│   │   └── ui/               # Shared Compose theme, WCAG 2.2 AA components, uncertainty overlays
│   └── feature/              # Feature screens (home, region-manager, preview, setup, driving, diagnostics, summary)
├── ml/                       # Python / PyTorch TCN experiments, evaluation, LiteRT float & INT8 export
│   ├── src/                  # Reusable preprocessing, windowing, models, metrics
│   ├── configs/              # Reproducible experiment configs (YAML/JSON)
│   ├── scripts/              # Training, replay, and LiteRT export entry points
│   └── tests/                # Pytest unit tests with small synthetic fixtures
├── datasets/                 # Dataset manifests, split definitions, schema docs (NO raw drives/binaries)
├── tools/                    # Offline region pack builder, manifest signer, trace replay utilities
└── backend/                  # (Deferred post-MVP) Static pack server / future FastAPI + PostgreSQL APIs
```

## 3. Module Ownership & GitHub Label Mapping

| GitHub Module Label | Target Path | Primary Owner |
|---|---|---|
| `module: android` | `android/app/`, `android/core/storage/` | `@rudraabhishek-collab` |
| `module: ui-ux` | `android/core/ui/`, `android/feature/` | `@rudraabhishek-collab` |
| `module: maps` | `android/core/maps/` | `@rudraabhishek-collab` |
| `module: sensors` | `android/core/sensors/` | `@sumittiwari1302` |
| `module: sensor-fusion` | `android/core/fusion/` | `@sumittiwari1302` |
| `module: navigation` | `android/core/navigation/` | `@sumittiwari1302` |
| `module: ai-ml` | `ml/` | `@shahkhushi0307` |
| `module: dataset` | `datasets/` | `@shahkhushi0307` |
| `module: infrastructure` | `.github/`, `tools/`, `docs/` | `@sumittiwari1302` / `@shahkhushi0307` |
| `module: backend` | `backend/` *(deferred post-MVP)* | `@rudraabhishek-collab` |

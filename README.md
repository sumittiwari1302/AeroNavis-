# AeroNavis

**Offline-first, AI-assisted Android car navigation during GNSS/GPS degradation and unavailability.**

> **Project Status:** Revision 2 — Planning & Specification Stage (Documentation Only). Application code, trained models, and field measurements await implementation and validation.

---

## Overview

AeroNavis is designed to let drivers download a region before leaving mobile coverage, search and route locally without internet access, and receive honest uncertainty feedback when satellite positioning becomes unreliable (such as beneath flyovers or inside tunnels). When position hypotheses disagree or validated tracking limits expire, AeroNavis pauses turn-specific directions rather than guessing.

### Planned Technical Stack

- **Android**: Kotlin, Jetpack Compose, Material 3, Coroutines, MVVM, Room, `SensorManager`, `LocationManager` (proposed floor: Android API 29)
- **Navigation & Sensor Fusion**: 15-dimensional error-state EKF in Kotlin with conditional vehicle constraints
- **Optional AI/ML**: PyTorch TCN experiments and LiteRT (CPU float & INT8) inference if promoted by validation gates
- **Offline Mapping & Routing**: MapLibre Native with prebuilt regional OpenStreetMap-derived packs (routing engine selection open between pinned GraphHopper reader and native engine such as Valhalla)

For the full reading order and technical specifications, see [docs/DOCUMENTATION_INDEX.md](docs/DOCUMENTATION_INDEX.md).

---

## Documentation

- [Planning Guide & Reading Order](docs/DOCUMENTATION_INDEX.md)
- [Product Requirements (PRD)](docs/PRD.md)
- [Technical Requirements (TRD)](docs/TRD.md)
- [System Design](docs/SYSTEM_DESIGN.md)
- [Evidence & Field Validation](docs/RESEARCH_FEASIBILITY_RISKS.md)
- [Technology Decision Matrix](docs/TECH_STACK_DECISION_MATRIX.md)
- [Offline Storage & Service Boundaries](docs/BACKEND_DATABASE_SCHEMA.md)
- [Driver Journeys](docs/APP_FLOW.md)
- [Android & Web Design Brief](docs/UI_UX_DESIGN_BRIEF.md)
- [Proposed Delivery Plan](docs/IMPLEMENTATION_PLAN.md)
- [Requirement Traceability Matrix](docs/REQUIREMENT_TRACEABILITY_MATRIX.md)

---

## Contributing

Contributions from first-time contributors, students, Android/Kotlin engineers, AI/ML researchers, navigation specialists, and technical writers are welcome!

- Read [CONTRIBUTING.md](CONTRIBUTING.md) for onboarding, environment status, branching, commit conventions, and PR guidelines.
- Review [CODE_OF_CONDUCT.md](CODE_OF_CONDUCT.md) for community standards.
- Check [SUPPORT.md](SUPPORT.md) for how to ask questions.
- Report security or privacy vulnerabilities privately following [SECURITY.md](SECURITY.md).

---

## Maintainers

AeroNavis is maintained by three core maintainers:

| Maintainer | GitHub | Focus Areas |
|---|---|---|
| **Sumit Tiwari** | [@sumittiwari1302](https://github.com/sumittiwari1302) | Calibration, sensor-fusion estimation, reference instrumentation, and recovery tests |
| **Khushi Shah** | [@shahkhushi0307](https://github.com/shahkhushi0307) | Dataset integrity, AI/ML modelling, and held-out evaluation |
| **Rudra Vashishth** | [@rudraabhishek-collab](https://github.com/rudraabhishek-collab) | Android, offline mapping, storage, performance, and web readiness |

---

## License

AeroNavis is licensed under the [MIT License](LICENSE) (`Copyright (c) 2026 Sumit Tiwari`).

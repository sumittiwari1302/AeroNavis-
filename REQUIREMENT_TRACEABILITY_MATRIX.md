# Requirement Traceability Matrix — AeroNavis

**Version:** 1.0  

Maps every MVP and Post-MVP PRD requirement across TRD, System Design, App Flow, UI/UX, Backend, Implementation Phase, and Validation.

| PRD ID | Feature | TRD Section | System Component | App Flow | UI Screen | Backend/API | Impl. Phase | Validation |
| :--- | :--- | :--- | :--- | :--- | :--- | :--- | :--- | :--- |
| **FR-001** | Capability Check | TRD §3, §4 | `SensorRepository` | §1 Launch | Screen 2 | N/A (On-device) | Phase 1 | Physical device check |
| **FR-002** | Permissions | TRD §3 | `PermissionManager` | §2 First-Time | Screen 2 | N/A (On-device) | Phase 1 | Permission denial test |
| **FR-003** | Calibration | TRD §4 | `CalibrationManager` | §3 Calibration | Screen 3 | N/A (On-device) | Phase 3 | Stationary & motion test |
| **FR-004** | Offline Maps | TRD §7 | `MapRepository` (`OfflineStorage`) | §1 Home | Screen 4, 7 | N/A (CDN/Local) | Phase 8 | Airplane mode render |
| **FR-005** | Offline Routing | TRD §7 | `GraphHopper` Engine | §1 Home | Screen 4, 5 | N/A (On-device) | Phase 8 | Offline route calc |
| **FR-006** | GNSS Monitoring | TRD §4 | `GnssQualityMonitor` | §4 Outage | Screen 5, 6 | N/A (On-device) | Phase 1, 5 | Tunnel / $C/N_0$ drop |
| **FR-007** | ES-EKF Fusion | TRD §6 | `EsEkfEngine` | §4 Outage | Screen 5, 6 | N/A (On-device) | Phase 4 | JUnit + Open-sky drive |
| **FR-008** | AI Velocity | TRD §5 | `TcnVelocityEstimator` (LiteRT) | §4 Outage | Screen 5 | N/A (On-device) | Phase 6, 7 | <15 ms latency + 60s outage |
| **FR-009** | Confidence UI | TRD §6 | `MapMatcher` + UI | §4 Outage | Screen 5 | N/A (On-device) | Phase 7 | Visual radius vs $r_{95}$ |
| **FR-010** | Sensor Health | TRD §4 | `SensorRepository` | §1 Nav | Screen 6 | N/A (On-device) | Phase 1 | Live Hz & NavIC display |
| **FR-011** | Session Summary | TRD §8 | `SessionDao` (Room) | §1 End | Screen 8 | N/A (Local Room) | Phase 8 | Local DB persistence |
| **FR-012** | Two-Wheeler Mode | Post-MVP | Separate Lean Model | Post-MVP | Screen 3 | N/A | Post-MVP | Deferred |
| **FR-014** | Optional Backend | Post-MVP | FastAPI + PostgreSQL | Post-MVP | N/A | `/v1/models/latest` | Post-MVP | Deferred |

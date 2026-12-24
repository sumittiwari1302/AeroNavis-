# Implementation Plan — AeroNavis

**Version:** 1.0  
**Status:** Approved for Engineering Planning  
**Team:** Sumit Tiwari, Khushi Shah, Rudraabhishek Sharma (Provisional Allocation)  

---

## 1. Development Strategy & MVP Boundaries

AeroNavis will be built in **dependency-driven phases** by a 3-person team. The **MVP** focuses strictly on **Car Mode**, **100% offline-first on-device operation**, **15-State ES-EKF**, **LiteRT TCN velocity estimation**, and **MapLibre + GraphHopper**. Two-Wheeler Mode, VIO, InEKF, and the optional FastAPI backend are **deferred to Post-MVP**.

## 2. Provisional Team Workstreams

| Member | Primary Workstream (Provisional) | Secondary Responsibilities |
| :--- | :--- | :--- |
| **Sumit Tiwari** | Navigation Math & Sensor Fusion (ES-EKF, NHC, Calibration) | GNSS Quality Monitor, Field Testing |
| **Khushi Shah** | AI/ML & Dataset Pipeline (Custom Car Data, PyTorch TCN, LiteRT INT8) | Model Evaluation, Quantization |
| **Rudraabhishek Sharma** | Android App, UI/UX & Mapping (Compose, MapLibre, GraphHopper, Room) | Sensor Acquisition, CI/CD |

## 3. Dependency-Driven Phases

1. **Phase 0 — Research & Planning (Complete)**: Finalize all 11 blueprint documents.
2. **Phase 1 — Android Skeleton & Sensor Logger**: Project setup, permissions, `SensorManager` (100 Hz) + `GnssStatus` logger.
3. **Phase 2 — Custom Car Dataset Collection**: Collect 10+ hours of smartphone-in-car IMU + open-sky GNSS data across urban, highway, and simulated-outage drives.
4. **Phase 3 — Calibration & Preprocessing**: Implement 5-second stationary calibration and `elapsedRealtimeNanos()` alignment.
5. **Phase 4 — Baseline ES-EKF + Car NHC**: Implement 15-state ES-EKF in Kotlin/JNI and validate against open-sky GNSS.
6. **Phase 5 — Controlled Outage Simulation**: Mask GNSS in software for 30s/60s/120s intervals to measure pure IMU+NHC drift.
7. **Phase 6 — AI TCN Training & LiteRT Export**: Train PyTorch TCN on custom car dataset, quantize to INT8, verify < 15 ms latency via `CompiledModel`.
8. **Phase 7 — Fusion Integration & Confidence UI**: Connect TCN velocity output to ES-EKF during outages; render uncertainty circle.
9. **Phase 8 — Offline Maps & GraphHopper Routing**: Integrate `maplibre-compose` + `.mbtiles` + GraphHopper `.osm.pbf`.
10. **Phase 9 — Field Testing & MVP Release**: Real tunnel/underpass drive tests, thermal/battery profiling, MVP v1.0 tag.

## 4. GitHub Repository & Issue Workflow

- **Branching**: `main` (protected) ← `develop` ← `feature/<issue-id>-<short-name>`.
- **Labels**: `epic`, `android`, `ai-ml`, `sensor-fusion`, `mapping`, `mvp`, `post-mvp`, `bug`, `field-test`.
- **Definition of Done**: Code reviewed by 1 peer, unit tests passing, zero lint errors, verified on physical Android device.

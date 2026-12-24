# Product Requirements Document (PRD) — AeroNavis

**Version:** 1.0  
**Status:** Approved for Engineering Planning  
**Team:** Sumit Tiwari, Khushi Shah, Rudraabhishek Sharma  

---

## 1. Document Overview

This Product Requirements Document (PRD) defines the product vision, user needs, functional requirements (`FR-*`), non-functional requirements (`NFR-*`), scope boundaries, and release priorities for **AeroNavis**. All requirements are aligned with the [Technical Requirements Document](file:///Users/tiwarisumitmanoj/Aero/TRD.md) and [System Design Document](file:///Users/tiwarisumitmanoj/Aero/SYSTEM_DESIGN.md).

## 2. Product Vision

AeroNavis is an **Android-first, offline-first intelligent navigation application** that maintains reliable positioning and heading estimation when Global Navigation Satellite System (GNSS) signals degrade or fail—such as in tunnels, underground parking, dense urban canyons, and forested areas—by fusing smartphone inertial sensors, AI-based motion estimation, and confidence-aware map matching.

## 3. Problem Statement

Conventional smartphone navigation apps rely almost exclusively on GNSS/GPS. When GNSS signals are blocked, attenuated, or affected by multipath reflections:
- Position jumps abruptly or freezes.
- Heading becomes erratic at low speeds or during turns.
- Navigation drift accumulates rapidly without external correction.
- Users receive no transparent indication of positioning uncertainty.

## 4. Proposed Solution

AeroNavis combines:
1. **Multi-Constellation GNSS & NavIC Monitoring**: Continuous tracking of satellite availability, signal-to-noise ratio ($C/N_0$), and Indian Regional Navigation Satellite System (NavIC / `CONSTELLATION_IRNSS`) where hardware-supported.
2. **Inertial Sensor Fusion**: High-rate (100 Hz) accelerometer and gyroscope data fused via an **Error-State Extended Kalman Filter (ES-EKF)**.
3. **AI-Based Motion Estimation**: An on-device **Temporal Convolutional Network (TCN)** running on **LiteRT** to estimate vehicle velocity and uncertainty during GNSS outages.
4. **Vehicle-Specific Motion Constraints**: Car-mode Non-Holonomic Constraints (NHC) in MVP, with Two-Wheeler mode planned post-MVP.
5. **Offline Maps & Confidence-Aware Map Matching**: **MapLibre Compose** for offline vector tile rendering and **GraphHopper** for offline routing.
6. **Transparent Confidence UI**: Real-time position uncertainty radius and sensor-health indicators.

## 5. Product Objectives

- **PO-1**: Provide continuous, offline-capable turn-by-turn and map-based navigation on Android smartphones.
- **PO-2**: Detect GNSS degradation/outages in real time and seamlessly transition to AI-aided inertial dead reckoning.
- **PO-3**: Communicate positioning uncertainty honestly to the user without misleading "fake precision."
- **PO-4**: Operate 100% on-device for core navigation in the MVP without requiring a backend server or internet connection.

## 6. Target Users & Personas

| Persona | Description | Primary Need |
| :--- | :--- | :--- |
| **Daily Urban Commuter (Car)** | Drives through urban canyons, flyovers, and underpasses daily. | Smooth navigation without position jumps under flyovers/tunnels. |
| **Highway & Rural Driver** | Travels through tunnels, forested highways, and low-connectivity zones. | Reliable offline maps and dead reckoning during long tunnel outages. |
| **Two-Wheeler Rider (Post-MVP)** | Commutes on motorcycles/scooters with handlebar-mounted phones. | Lean-aware navigation that does not break during turns. |

## 7. User Pain Points

- Sudden route recalculations caused by GNSS multipath jumps in cities.
- Frozen navigation arrows inside tunnels and underground parking garages.
- High mobile data consumption or total app failure in zero-network zones.
- No visibility into whether the phone's position estimate is trustworthy.

## 8. User Journeys

1. **First-Time Setup**: Install app → Grant Location & High-Sampling-Rate Sensor permissions → Run device capability check (GNSS, IMU, NavIC, Barometer) → Download offline regional map pack.
2. **Pre-Drive Calibration**: Select Vehicle Mode (Car) → Mount phone rigidly → Perform 5-second stationary/straight-drive calibration.
3. **Active Navigation & GNSS Outage**: Start route → Drive into tunnel → GNSS quality drops → App switches to ES-EKF + TCN dead reckoning → Uncertainty radius expands visually → Exit tunnel → GNSS recovers smoothly without abrupt jump.

## 9. Core Product Features (MoSCoW Prioritization)

### Must Have — MVP
- **FR-001**: Device Capability & Sensor Availability Detection (GNSS, Raw GNSS, NavIC, Accelerometer, Gyroscope, Barometer).
- **FR-002**: Permission Management (Fine/Coarse Location, `HIGH_SAMPLING_RATE_SENSORS`).
- **FR-003**: Car Mode Selection & Phone-to-Vehicle Mounting Calibration.
- **FR-004**: Offline Map Rendering via MapLibre Compose & `.mbtiles` / `OfflineStorage`.
- **FR-005**: Offline Point-to-Point Routing via embedded GraphHopper (`.osm.pbf`).
- **FR-006**: Real-Time GNSS Quality Monitoring & Outage Detection (`GnssStatus` $C/N_0$, satellite count, accuracy).
- **FR-007**: On-Device ES-EKF Sensor Fusion (100 Hz IMU + GNSS + Car NHC).
- **FR-008**: On-Device TCN Velocity Estimation via LiteRT (INT8) during GNSS outages.
- **FR-009**: Confidence-Aware Map Matching & Visual Uncertainty Radius.
- **FR-010**: GNSS & Sensor-Health Status Dashboard.
- **FR-011**: Navigation Session Summary (distance, outage duration, average confidence).

### Should Have — After MVP
- **FR-012**: Two-Wheeler Mode with lean-angle-aware motion model and vibration filtering.
- **FR-013**: Barometer-assisted vertical/elevation change detection (multi-level roads/underpasses).
- **FR-014**: Optional Minimal Backend (FastAPI) for OTA LiteRT model updates and opt-in anonymized telemetry.

### Could Have — Future
- **FR-015**: Visual-Inertial Odometry (VIO) assisted mode for low-speed underground parking.
- **FR-016**: Invariant EKF (InEKF) upgrade for extended (>5 min) GNSS outages.
- **FR-017**: OBD-II / Bluetooth wheel-speed external sensor integration.

### Won't Have — Current Scope
- **FR-018**: Cloud-based real-time sensor fusion or server-side AI inference.
- **FR-019**: iOS native application.
- **FR-020**: Live traffic, social reporting, or ad-supported POI search.
- **FR-021**: Unverified LoRA test-time model adaptation in production.

## 10. Detailed Functional Requirements

| ID | Feature | User Action | System Response | Priority |
| :--- | :--- | :--- | :--- | :--- |
| **FR-001** | Capability Check | Opens app | Queries `SensorManager` and `LocationManager`; displays supported sensors & NavIC status. | Must |
| **FR-002** | Permissions | Responds to prompt | Requests `ACCESS_FINE_LOCATION`; gracefully degrades to sensor-only demo if denied. | Must |
| **FR-003** | Calibration | Taps "Calibrate" | Collects 3–5 s stationary IMU data to estimate initial gyro bias and gravity vector. | Must |
| **FR-004** | Offline Maps | Downloads region | Stores vector tile pyramid locally via MapLibre `OfflineStorage`. | Must |
| **FR-005** | Offline Routing | Selects destination | Computes shortest/fastest car route locally using GraphHopper `.osm.pbf`. | Must |
| **FR-006** | GNSS Monitoring | Drives | Evaluates $C/N_0$, satellite count, and position innovation; flags `GOOD`, `DEGRADED`, or `OUTAGE`. | Must |
| **FR-007** | ES-EKF Fusion | Drives | Propagates 15-state filter at 100 Hz; updates with GNSS (when valid) and Car NHC. | Must |
| **FR-008** | AI Velocity | Enters GNSS outage | Feeds 100 Hz IMU window to LiteRT TCN model; outputs 2D velocity + uncertainty to ES-EKF. | Must |
| **FR-009** | Confidence UI | Views map | Renders translucent uncertainty circle proportional to ES-EKF covariance $P$. | Must |
| **FR-010** | Sensor Health | Opens dashboard | Displays live IMU rate, GNSS $C/N_0$, NavIC count, and filter state. | Must |
| **FR-011** | Session Summary | Ends navigation | Saves local summary: total distance, GNSS outage time, max uncertainty. | Must |

## 11. Non-Functional Requirements

- **NFR-001 (Latency)**: End-to-end navigation pose update rate ≥ 20 Hz; UI map frame rate ≥ 30 FPS.
- **NFR-002 (AI Inference)**: TCN LiteRT INT8 inference latency ≤ 15 ms per window on mid-range Android CPU/NPU.
- **NFR-003 (Offline Operation)**: 100% of MVP navigation, routing, and AI inference must function with Airplane Mode enabled (after map pack download).
- **NFR-004 (Battery & Thermal)**: Continuous navigation power draw should avoid triggering Android `THERMAL_STATUS_SEVERE` under normal cabin conditions.
- **NFR-005 (Privacy)**: Raw IMU/GNSS logs must remain strictly on-device unless explicitly exported by the user for research.
- **NFR-006 (Compatibility)**: Support Android 10 (API 29) and above; target Android 14/15 (API 34/35).

## 12. Assumptions & Dependencies

- **Assumption A-1**: The smartphone is rigidly mounted to the vehicle dashboard/windshield in Car Mode.
- **Assumption A-2**: A custom smartphone-in-car IMU+GNSS dataset will be collected by the team, as pedestrian datasets (RoNIN, OxIOD) do not generalize to car dynamics.
- **Dependency D-1**: Availability of regional OpenStreetMap `.osm.pbf` extracts for GraphHopper.

## 13. Success Metrics (Proposed Targets — Unverified)

- **SM-1**: Seamless GNSS-to-dead-reckoning handover with < 2.0 m position discontinuity.
- **SM-2**: Car-mode GNSS outage drift < 5% of distance traveled over 60-second outages (target to be validated in field tests).
- **SM-3**: Zero crashes across 30-minute continuous offline navigation sessions.

## 14. Risks & Release Priorities

- **Release 0.1 (Alpha)**: Sensor logger, capability checker, offline MapLibre map.
- **Release 0.5 (Beta)**: ES-EKF + Car NHC + GraphHopper offline routing.
- **Release 1.0 (MVP)**: Full TCN LiteRT integration, confidence UI, and field-validated Car Mode.

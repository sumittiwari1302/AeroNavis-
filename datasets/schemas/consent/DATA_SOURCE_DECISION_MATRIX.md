# Pilot Data Source Decision Matrix

This matrix evaluates candidate inertial, GNSS, and reference data sources for **AeroNavis** car-mounted development, tooling, and validation (Issue `#2`). No unlicensed collection, public raw traces, or test-set model tuning is permitted.

## 1. Source Inventory, Licensing & Classification

| Candidate Source | Provenance & Reference | License / Terms & Revision | Permitted Uses | Redistribution & Retention Conditions | Classification |
|---|---|---|---|---|---|
| **Team Consented Car Pilot Drives** | Collected by AeroNavis team in mounted cars with synchronized RTK/INS reference ([RESEARCH_FEASIBILITY_RISKS.md](../../../docs/RESEARCH_FEASIBILITY_RISKS.md)) | Team pilot informed consent (private custody; see [PILOT_CONSENT_CHECKLIST.md](PILOT_CONSENT_CHECKLIST.md)) | Internal car alignment, filter tuning (calibration split), held-out car evaluation, optional TCN comparison | **No public raw-trace redistribution.** Encrypted app-private storage; defined expiry; delete on withdrawal or deadline. | **PERMITTED** (for car validation & training under consent) |
| **Synthetic / Simulated Inertial Fixtures** | Generated deterministically by AeroNavis test scripts (no real coordinates/drivers) | Project MIT License ([LICENSE](../../../LICENSE)) | Unit tests, CI replay, timestamp/covariance/gap regression tests | Freely redistributable in repository fixtures; cannot claim real-world accuracy. | **PERMITTED** (for unit/CI testing only) |
| **KITTI / AI-IMU Car Dead-Reckoning Literature Benchmark** | Public academic car benchmark referenced in *AI-IMU Dead-Reckoning* ([arXiv:1904.06064](https://arxiv.org/abs/1904.06064)) | Upstream dataset terms must be verified & recorded before any download; non-commercial/attribution terms apply | Offline algorithm prototyping and baseline sanity checks only | **Do not commit raw data to Git.** Cannot certify target Android phone/mount accuracy. | **PERMITTED (Tooling/Prototyping Only)** — **EXCLUDED** for Android release qualification |
| **Pedestrian Inertial Datasets** (e.g., OxIOD / RoNIN-style walking traces) | Academic smartphone pedestrian datasets noted in [RESEARCH_FEASIBILITY_RISKS.md](../../../docs/RESEARCH_FEASIBILITY_RISKS.md) | Upstream academic license (verify per dataset before use) | Parser, windowing, and pipeline tooling smoke tests only | **Do not commit raw data to Git.** | **EXCLUDED** for mounted-car validation or model training |
| **Motorcycle / Two-Wheeler Traces** | Two-wheeler inertial/GNSS recordings ([PRD.md](../../../docs/PRD.md) FR-012) | N/A (out of MVP scope) | Deferred to post-MVP FR-012 motorcycle track | Excluded from car MVP. | **EXCLUDED** |
| **Google Maps / 3D SDK Content** | Optional parked preview imagery ([SYSTEM_DESIGN.md](../../../docs/SYSTEM_DESIGN.md)) | [Google Maps Platform Terms](https://cloud.google.com/maps-platform/terms) §3.2.3 | Parked visual preview only if separately approved | **Strictly prohibited** in offline packs, training, or datasets. | **EXCLUDED** |
| **Unlicensed / Unclear-Rights Public Traces** | Web-scraped drives, third-party logs without explicit redistribution/training rights | Unverified / missing license | None | **Blocked** from fixtures, training, and evaluation. | **EXCLUDED** |

---

## 2. Technical Channel, Mount & Dynamics Comparison

| Candidate Source | Phone Mount | Sampling & Timestamps | Gyro & Accel Channels | Reference System | Terrain & Driving Modes | Car-Constraint Suitability |
|---|---|---|---|---|---|---|
| **Team Consented Car Pilot** | Rigidly mounted car cradle (verified stationary + in-motion yaw) | `SensorEvent.timestamp` & `Location.elapsedRealtimeNanos` at 100 Hz (10,000 μs) | 3-axis calibrated/uncalibrated gyro + accel (m/s², rad/s) | Synchronized independent RTK/INS + surveyed tunnel control points | Urban flyovers, tunnels, parallel roads, stops, reverse, turns | **Suitable** — matches target Android mount, clock domain, and car dynamics |
| **Synthetic Test Fixtures** | Idealized / parameterized mount | Deterministic monotonic synthetic timestamps | Exact synthetic 6-DOF IMU | Exact synthetic ground truth | Controlled edge cases (gaps, stops, turns) | **Tooling/Unit Only** — no real sensor noise/bias physics |
| **KITTI / AI-IMU Benchmark** | Vehicle-fixed industrial rig (not consumer phone mount) | Vehicle/sensor rig clock (not Android `elapsedRealtimeNanos`) | Industrial IMU (different noise/saturation profile than phone) | Differential GPS/INS | European urban/highway car driving | **Partial** — car dynamics apply, but mount/phone hardware differs |
| **Pedestrian Datasets** | Handheld, pocket, bag, or swinging arm | Phone IMU (varies by dataset) | 3-axis gyro + accel | Motion capture / optical / VIO | Walking, stairs, turns in place | **Unsuitable** — violates mounted-car constraints |
| **Motorcycle Traces** | Handlebar/body mount with high-frequency engine vibration | Phone/logger IMU | 3-axis gyro + accel | GNSS / INS | Leaning turns, high vibration, lane filtering | **Unsuitable** — violates 4-wheel car constraints |

---

## 3. Why Pedestrian and Two-Wheeler Traces Cannot Validate Mounted-Car Constraints

1. **Non-holonomic lateral and vertical zero-velocity constraints (ZUPT) fail**:
   - The AeroNavis 15-DOF error-state EKF ([TRD.md](../../../docs/TRD.md) §3) applies soft lateral and vertical zero-velocity constraints in the vehicle frame (`forward, left, up`).
   - **Pedestrians** step laterally, sway, climb stairs, and experience sharp vertical heel-strike impulses; **motorcycles** lean into turns (significant roll angle coupled with lateral acceleration). Applying car lateral/vertical constraints to either produces false corrections and invalidates covariance calibration.
2. **Mount-to-vehicle yaw alignment assumptions fail**:
   - Stationary + straight-line acceleration/braking yaw alignment (`FR-003`) assumes a rigid phone-to-4-wheel-chassis relationship. Handheld/pocket pedestrian motion has continuously varying phone-to-body orientation, and motorcycle mounts experience steering-head rotation and heavy vibration.
3. **Speed and stop signatures differ**:
   - Walking speed (~1–2 m/s) and step periodicity do not test highway/urban car speeds, tunnel coasting horizons (`SM-2`), or stationary engine/road vibration profiles.

---

## 4. Decision Gate Summary

- **Only Team Consented Car Pilot Drives** (collected under [PILOT_CONSENT_CHECKLIST.md](PILOT_CONSENT_CHECKLIST.md)) are **Permitted** for mounted-car calibration, held-out evaluation, and optional TCN training/promotion.
- **Any source with unclear license or redistribution rights** is **Excluded** and blocked from entering public fixtures or model training.

# Technical Requirements Document (TRD) — AeroNavis

**Version:** 1.0  
**Status:** Approved for Engineering Planning  

---

## 1. Technical Overview

This document specifies the hardware, software, sensor, AI/ML, sensor-fusion, mapping, storage, and performance requirements for **AeroNavis**. Every technology choice is backed by the [Tech Stack Decision Matrix](file:///Users/tiwarisumitmanoj/Aero/TECH_STACK_DECISION_MATRIX.md).

## 2. Recommended Technology Stack (Summary)

| Layer | Selected Technology | MVP / Future |
| :--- | :--- | :--- |
| **Mobile OS & Language** | Android (API 29+), Kotlin 2.0+ | MVP |
| **UI Framework** | Jetpack Compose + Material 3 | MVP |
| **Architecture** | Clean Architecture + MVVM + Coroutines/Flow | MVP |
| **Maps & Rendering** | MapLibre Native Android (`maplibre-compose`) | MVP |
| **Offline Routing** | Embedded GraphHopper (`.osm.pbf`) | MVP |
| **AI Training** | Python 3.11+, PyTorch | MVP |
| **On-Device Inference** | Google AI Edge **LiteRT** (`CompiledModel` API, INT8) | MVP |
| **Sensor Fusion** | Custom 15-State **ES-EKF** (Kotlin / C++ JNI) | MVP |
| **Backend (Optional)** | FastAPI + PostgreSQL | Future (Post-MVP) |

## 3. Android & Device Compatibility Requirements

- **Minimum SDK**: Android 10 (API Level 29) — mandatory support for raw GNSS measurements (`GnssMeasurement`).
- **Target SDK**: Android 14/15 (API 34/35).
- **Required Permissions**:
  - `ACCESS_FINE_LOCATION` & `ACCESS_COARSE_LOCATION`
  - `HIGH_SAMPLING_RATE_SENSORS` (required on Android 12+ for IMU sampling > 200 Hz without `SecurityException`).
  - `FOREGROUND_SERVICE` / `FOREGROUND_SERVICE_LOCATION` (for continuous navigation).

## 4. Sensor & GNSS Requirements

- **Accelerometer (`Sensor.TYPE_ACCELEROMETER`)**: Minimum 100 Hz sampling rate.
- **Gyroscope (`Sensor.TYPE_GYROSCOPE`)**: Minimum 100 Hz sampling rate.
- **Barometer (`Sensor.TYPE_PRESSURE`)**: Optional; queried at 1–5 Hz if present.
- **Time Synchronization**: All sensor events and location updates MUST be aligned using `SystemClock.elapsedRealtimeNanos()` (monotonic clock including deep sleep).
- **GNSS & NavIC**:
  - Primary: `LocationManager` + `GnssStatus.Callback` for satellite count, $C/N_0$, and constellation type.
  - NavIC: Detected via `GnssStatus.CONSTELLATION_IRNSS` (L5/L1 bands on supported chipsets).
  - Raw GNSS: `GnssMeasurementsEvent.Callback` used opportunistically where hardware supports it.

## 5. AI/ML & Dataset Requirements

- **Model Architecture**: Temporal Convolutional Network (TCN) with causal dilated 1D convolutions.
  - *Input*: Sliding window of 200 samples (2.0 s @ 100 Hz) of 6-axis IMU data $(a_x, a_y, a_z, \omega_x, \omega_y, \omega_z)$ rotated to vehicle frame.
  - *Output*: 2D horizontal velocity $(v_x, v_y)$ and aleatoric uncertainty $(\sigma_{vx}, \sigma_{vy})$.
- **Why Not Pedestrian Datasets**: RoNIN, RIDI, and OxIOD capture human walking dynamics (step periodicity). They CANNOT be used to train Car or Two-Wheeler models.
- **Training Data**: Custom smartphone-in-car dataset collected by the team using dual-phone or RTK-GNSS/reference logging, supplemented by KITTI/Oxford RobotCar for baseline kinematics research only.
- **Deployment Pipeline**: PyTorch → ONNX / `ai-edge-torch` → LiteRT `.tflite` (INT8 Post-Training Quantization) → Android `assets/` → `CompiledModel` API (NPU/GPU/CPU fallback).

## 6. Sensor-Fusion Requirements (ES-EKF)

- **Filter Type**: 15-State Error-State Extended Kalman Filter (ES-EKF).
- **State Vector ($\mathbf{x}$)**:
  - Position $\mathbf{p} \in \mathbb{R}^3$ (local ENU frame)
  - Velocity $\mathbf{v} \in \mathbb{R}^3$
  - Orientation $\mathbf{q} \in SO(3)$ (unit quaternion)
  - Accelerometer bias $\mathbf{b}_a \in \mathbb{R}^3$
  - Gyroscope bias $\mathbf{b}_g \in \mathbb{R}^3$
- **Updates**:
  - GNSS position/velocity update (when `GNSS_QUALITY == GOOD` and Mahalanobis gating passes).
  - Car Non-Holonomic Constraints (NHC): pseudo-measurement $v_y = 0, v_z = 0$ in vehicle body frame.
  - TCN AI velocity update (only during `GNSS_QUALITY == OUTAGE` or `DEGRADED`, weighted by predicted $\sigma_v$).

## 7. Mapping & Offline Storage Requirements

- **Vector Tiles**: MapLibre `OfflineStorage` tile pyramids or bundled `.mbtiles` (SQLite).
- **Routing Graph**: Regional `.osm.pbf` compiled locally by GraphHopper into `graphhopper-cache/` in app internal storage.
- **Storage Budget**: ~150–400 MB per metropolitan/state region (tiles + routing graph).

## 8. Performance, Security & Privacy Requirements

- **Inference Threading**: LiteRT `CompiledModel` creation, execution, and closure MUST run on a single dedicated background dispatcher.
- **Privacy**: No continuous raw sensor or location data leaves the device. All local logs are stored in app-private `Context.filesDir`.
- **Testing**: Unit tests for ES-EKF math (JUnit), instrumented tests for LiteRT latency, and field drive tests with open-sky GNSS ground truth + simulated outages.

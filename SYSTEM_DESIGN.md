# System Design Document — AeroNavis

**Version:** 1.0  
**Status:** Approved for Engineering Planning  

---

## 1. System Overview

AeroNavis is an **offline-first, on-device** Android navigation system. All real-time sensor acquisition, preprocessing, AI velocity inference, Error-State Extended Kalman Filter (ES-EKF) sensor fusion, map matching, and map rendering execute locally on the smartphone.

## 2. High-Level Architecture

```mermaid
flowchart TB
    subgraph OnDevice["Android Smartphone (100% Offline-First MVP)"]
        SA["Sensor Acquisition (IMU 100Hz, GNSS, NavIC)"]
        SP["Sensor Preprocessing & Frame Alignment"]
        GM["GNSS Quality Monitor & Outage Detector"]
        AI["LiteRT TCN Inference (INT8)"]
        EKF["15-State ES-EKF + Car NHC"]
        MM["Confidence-Aware Map Matcher"]
        UI["MapLibre Compose + GraphHopper UI"]
        DB["Local Room DB & Offline Tiles"]

        SA --> SP
        SA --> GM
        SP --> EKF
        SP --> AI
        AI -->|"v_ai, sigma_v (Outage Only)"| EKF
        GM -->|"Quality State & Gating"| EKF
        EKF -->|"Pose + Covariance P"| MM
        MM --> UI
        DB --> UI
        DB --> MM
    end

    subgraph TrainingEnv["Offline Training Environment (Python / PyTorch)"]
        DS["Custom Smartphone-in-Car Dataset"]
        TR["PyTorch TCN Training & Eval"]
        EXP["ai-edge-torch + INT8 Quantization"]
        DS --> TR --> EXP
    end

    EXP -.->|"Bundled in APK assets/ (MVP)"| AI
```

## 3. Android Internal Architecture

AeroNavis follows **Clean Architecture + MVVM**:
- **Data Layer**: `SensorRepository` (`SensorManager`, `LocationManager`, `GnssStatus`), `MapRepository` (`OfflineStorage`, `GraphHopper`), `SessionDao` (Room).
- **Domain / Engine Layer**: `CalibrationManager`, `GnssQualityMonitor`, `EsEkfEngine` (Kotlin/C++ JNI), `TcnVelocityEstimator` (LiteRT `CompiledModel`), `MapMatcher`.
- **Presentation Layer**: Jetpack Compose Screens + `NavigationViewModel` exposing `StateFlow<NavigationUiState>`.

## 4. Sensor Acquisition & Preprocessing

- **Sampling**: `Sensor.TYPE_ACCELEROMETER` and `Sensor.TYPE_GYROSCOPE` registered at `SENSOR_DELAY_FASTEST` (capped/resampled to 100 Hz).
- **Synchronization**: All events carry `event.timestamp` in `SystemClock.elapsedRealtimeNanos()`.
- **Coordinate Transformation**: Phone body frame $(X_p, Y_p, Z_p)$ is rotated to Vehicle frame $(X_v\text{ forward}, Y_v\text{ left}, Z_v\text{ up})$ using the rotation matrix $\mathbf{R}_p^v$ estimated during the 5-second stationary/straight-drive calibration.

## 5. GNSS Quality Monitoring & Outage Handling

```mermaid
stateDiagram-v2
    [*] --> GOOD: Satellites >= 6 & HDOP < 2.0 & Innovation < Gate
    GOOD --> DEGRADED: Satellites < 6 OR CN0 < 22 dB-Hz
    DEGRADED --> OUTAGE: Satellites < 4 OR No Fix > 2.0s
    OUTAGE --> RECOVERY: Valid Fix Returns & Innovation Stabilizes
    RECOVERY --> GOOD: Covariance Converges
```

## 6. Sensor Fusion (15-State ES-EKF)

- **Prediction (100 Hz)**: Integrates bias-corrected IMU $(\mathbf{a}_m - \mathbf{b}_a, \boldsymbol{\omega}_m - \mathbf{b}_g)$ to propagate nominal state $(\mathbf{p}, \mathbf{v}, \mathbf{q})$ and error-state covariance $\mathbf{P}_{15\times 15}$.
- **Measurement Updates**:
  1. **GNSS Update** (1 Hz, when `GOOD`): Updates $\mathbf{p}, \mathbf{v}$ with Mahalanobis distance gating ($\chi^2$ test) to reject multipath jumps.
  2. **Car NHC Update** (20 Hz): Pseudo-measurement $v_y^v = 0, v_z^v = 0$ in vehicle frame.
  3. **TCN AI Velocity Update** (10 Hz, when `OUTAGE` or `DEGRADED`): Updates $\mathbf{v}$ using LiteRT TCN output, with measurement noise $\mathbf{R}_{ai} = \text{diag}(\sigma_{vx}^2, \sigma_{vy}^2)$.

## 7. AI Training & Deployment Pipeline

```mermaid
flowchart LR
    A["Custom Car Dataset (IMU + RTK/Open-Sky GNSS)"] --> B["Windowing (200x6 @ 100Hz) & Vehicle Frame Align"]
    B --> C["PyTorch TCN Training (Gaussian NLL Loss)"]
    C --> D["Evaluation (ATE, RTE, Drift/min)"]
    D --> E["ai-edge-torch Export + INT8 PTQ"]
    E --> F["model_int8.tflite in APK assets/"]
    F --> G["LiteRT CompiledModel (NPU/GPU/CPU)"]
```

## 8. Offline Maps & Confidence-Aware Map Matching

- **Map Rendering**: `maplibre-compose` renders offline vector tiles from `OfflineStorage` or `.mbtiles`.
- **Map Matching**: Snaps position to GraphHopper road network **only** when the ES-EKF uncertainty radius $r_{95}$ is smaller than road-separation distance; otherwise renders the raw uncertainty circle honestly without false snapping.

## 9. Security & Privacy Boundaries

- Zero raw sensor telemetry is transmitted off-device.
- All local session summaries and optional debug logs reside in app-private storage (`Context.filesDir`).

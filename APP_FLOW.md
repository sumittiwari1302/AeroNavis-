# Application Flow Document — AeroNavis

**Version:** 1.0  
**Status:** Approved for Engineering Planning  

---

## 1. Complete Application Flow

```mermaid
flowchart TD
    Launch["App Launch & Splash"] --> Perm{"Location & Sensor Permissions?"}
    Perm -->|Denied| PermErr["Permission Rationale & Limited Mode"]
    Perm -->|Granted| Cap["Device Capability Check (IMU, GNSS, NavIC)"]
    Cap -->|Missing Gyro/Accel| Unsup["Unsupported Device Screen"]
    Cap -->|Supported| Home["Home Screen (Map + Offline Status)"]
    Home --> OfflineMgr["Offline Map Manager"]
    Home --> Calib["Pre-Drive Calibration (5s Stationary)"]
    Calib --> Nav["Active Navigation (ES-EKF + GNSS)"]
    Nav --> Outage{"GNSS Quality?"}
    Outage -->|GOOD| GnssFuse["GNSS + IMU + NHC Fusion"]
    Outage -->|DEGRADED / OUTAGE| AiFuse["TCN LiteRT + IMU + NHC Dead Reckoning"]
    AiFuse --> Recov["GNSS Recovery & Smooth Innovation Blend"]
    Recov --> GnssFuse
    Nav --> End["End Session -> Session Summary"]
```

## 2. First-Time User & Permission Flow

- **User Action**: Launches AeroNavis for the first time.
- **System Action**: Displays onboarding explaining offline-first AI dead reckoning → Requests `ACCESS_FINE_LOCATION` (and checks `HIGH_SAMPLING_RATE_SENSORS` in manifest).
- **Failure / Denial**: If location is denied, AeroNavis enters a **Sensor-Only Diagnostic Mode** (shows live IMU/sensor health) and prompts the user to grant location in Settings before starting navigation.

## 3. Calibration Flow

- **User Action**: Mounts phone rigidly in Car mount, selects **Car Mode**, taps **Calibrate**.
- **System Action**: Collects 5 seconds of stationary 100 Hz IMU data → Estimates initial gyroscope bias $\mathbf{b}_g$ and gravity vector $\mathbf{g}$ to align phone-to-vehicle pitch/roll.
- **Failure**: If excessive motion is detected during the 5-second window, calibration restarts with a prompt: *"Keep vehicle stationary during calibration."*

## 4. GNSS Outage & Recovery Flow

```mermaid
flowchart LR
    A["GNSS GOOD"] -->|"Satellites < 4 or CN0 < 22 dB-Hz"| B["Flag OUTAGE"]
    B --> C["Activate LiteRT TCN Velocity"]
    C --> D["ES-EKF Propagates + TCN + NHC"]
    D --> E["Expand Uncertainty Circle"]
    E -->|"Valid GNSS Fix Returns"| F["Mahalanobis Innovation Gate"]
    F -->|"Passes Gate"| G["Smooth Kalman Gain Blend"]
    G --> A
```

- **Thermal / Battery Handling**: If Android `PowerManager.getCurrentThermalStatus()` reaches `THERMAL_STATUS_SEVERE`, AeroNavis reduces map FPS from 30 to 15 FPS and lowers TCN inference rate from 10 Hz to 5 Hz while keeping 100 Hz ES-EKF propagation intact.

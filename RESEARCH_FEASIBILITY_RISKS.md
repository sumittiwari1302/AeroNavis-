# Research, Feasibility, Risks & Validation — AeroNavis

**Version:** 1.0  
**Status:** Approved for Engineering Planning  

---

## 1. Critical Feasibility Assessment

| Domain | Feasibility | Key Finding & Engineering Decision |
| :--- | :--- | :--- |
| **Android GNSS & NavIC** | **High** | `GnssMeasurement` & `GnssStatus.CONSTELLATION_IRNSS` are supported on Android 10+ (API 29+) on compatible chipsets. |
| **Datasets (RoNIN/OxIOD)** | **Low for Vehicles** | RoNIN, RIDI, and OxIOD are **pedestrian** datasets. They cannot train Car or Two-Wheeler models. Custom smartphone-in-car data collection is mandatory. |
| **Car Mode (ES-EKF + NHC + TCN)** | **High** | Rigid dashboard mounting + Car NHC ($v_y=0, v_z=0$) + TCN velocity estimation is proven and lightweight for 1–3 min outages. |
| **Two-Wheeler Mode** | **Medium (Post-MVP)** | Motorcycles lean into turns; apparent gravity aligns with bike centerline, breaking car NHC. Requires separate lean-aware model & vibration isolation. |
| **Visual-Inertial (VIO)** | **Low for MVP** | Continuous camera + feature tracking causes severe thermal throttling, rolling-shutter distortion, and battery drain on mid-range phones. Deferred. |
| **LoRA Online Adaptation** | **Unverified** | Without ground-truth velocity during outages, test-time LoRA risks catastrophic drift. Excluded from MVP. |

## 2. Risk Register

| ID | Risk Description | Prob. | Impact | Severity | Mitigation & Fallback |
| :--- | :--- | :--- | :--- | :--- | :--- |
| **R-01** | Pedestrian datasets fail on cars | High | High | **Critical** | Collect custom smartphone-in-car dataset before training TCN. |
| **R-02** | Phone mount slips/rotates mid-drive | Medium | High | **High** | Detect sudden gravity-vector shift; prompt re-calibration; relax NHC. |
| **R-03** | Thermal throttling in windshield mount | High | Medium | **High** | Reduce map FPS (30→15) & TCN rate (10→5 Hz) on `THERMAL_STATUS_SEVERE`. |
| **R-04** | TCN INT8 quantization accuracy drop | Medium | Medium | **Medium** | Validate RMSE/ATE post-PTQ; fall back to FP16 if drift > 2× FP32. |
| **R-05** | GraphHopper `.osm.pbf` OOM on low-RAM phones | Medium | Medium | **Medium** | Pre-compile regional graphs or use smaller state/city extracts. |

## 3. Validation Strategy & Measurable Metrics

All metrics are **proposed targets** until verified in field tests:
- **Position Error (RMSE & 95th Percentile)**: Measured against open-sky RTK/GNSS reference during 60-second simulated outages.
- **Drift per Minute**: Target < 5% of distance traveled in Car Mode during 60s outage.
- **Handover Discontinuity**: Target < 2.0 m jump when transitioning `OUTAGE` → `GOOD`.
- **LiteRT Inference Latency**: Target ≤ 15 ms per 200×6 window on mid-range Snapdragon CPU/NPU.
- **Test Scenarios**: Open-sky highway, urban canyon, tunnel, underground parking, and thermal stress (30-min continuous drive).

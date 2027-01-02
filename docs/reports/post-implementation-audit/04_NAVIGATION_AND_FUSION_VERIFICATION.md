# 04 — Navigation and Fusion Verification

---

## 1. Baseline Fusion & Navigation Architecture

Verified live wiring across `:app`, `:core:sensors`, `:core:fusion`, and `:core:navigation`:
- `TripService` creates `SensorCaptureAdapter`, `AndroidThermalAdapter`, and `LocationManager` listeners, forwarding events to `TripController` → `TripCoordinator` → `TripMotion` / `TripEstimatorOwner`.
- `TripMotion` performs parked rest calibration (`RestAlignmentEstimator` over 5 s stationary window, invalidating if speed ≥ 0.5 m/s), maintains `CadenceTracker` and `SensorHealthMonitor`, propagates `NominalPosePropagator`, and dispatches `EstimatorEvent.ImuPair` and `EstimatorEvent.MountStatus` to `TripEstimatorOwner`.
- `TripEstimatorOwner` coordinates `GnssQualityStateMachine`, `GnssMeasurementFuser`, `ErrorStateCovariance`, conditional `CarMotionConstraint` (NHC), and `HorizontalConfidenceCalculator`, publishing `PublishedPose` via `uiPoseFlow`.
- `TripCoordinator` consumes `PublishedPose`, runs `RoadHypothesisScorer` + `LocalCarRouter` + `GuidancePolicyEngine`, and surfaces `Journey` / `DrivingView` + `VoiceNavigationCoordinator`.

## 2. Safety & `sigma_mps` Isolation

- Grep across `android/app/src/main/` and `android/core/` confirms `sigma_mps` and `ExperimentalMotionObservation` are **never** connected to `ErrorStateCovariance`, `CarMotionConstraint`, or `TripEstimatorOwner`.
- Both `LiteRtMotionModelRuntime` and `GatedExperimentalMotionBridge` / `DynamicRangeTcnSession` explicitly hardcode `sigmaCalibratedForFusion = false`.
- Unqualified ML predictions cannot override GNSS or inertial navigation.

## 3. Status

- **Software Pipeline:** `PASS`
- **Physical Car Road Qualification:** `BLOCKED` (no physical Android device / field drive hardware available on host).

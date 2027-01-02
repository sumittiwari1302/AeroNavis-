# 03 — Sensor-to-ML Pipeline Verification

---

## 1. End-to-End Pipeline Trace

Intended path:
`Android SensorManager → SensorCaptureAdapter → SensorTimeline → TripMotion → MotionWindowAdapter → LiteRT Interpreter → Validated Output`

| Stage | Source File | Status | Notes |
| --- | --- | --- | --- |
| Hardware sensor capture | `android/core/sensors/.../SensorCaptureAdapter.kt` | `PASS` | Captures accelerometer, gyroscope, rotation |
| Ordered timeline | `android/core/sensors/.../SensorTimeline.kt` | `PASS` | Enforces monotonic ordering and gap/overflow counters |
| Trip motion & FLU frame | `android/app/.../trip/estimator/TripMotion.kt` | `PASS` | Pairs accel/gyro, applies `MountedFrame`, emits `EstimatorEvent.ImuPair` |
| Window adapter & parity | `android/app/.../motion/adapter/MotionWindowAdapter.kt` | `PASS` | Golden Python–Android parity verified via `verify_parity.py` |
| Live wiring into `TripMotion` / `TripService` | `TripMotion.kt`, `TripService.kt` | `NOT IMPLEMENTED` | Zero references to `MotionWindowAdapter`, `LiteRtMotionModelRuntime`, `GoogleLiteRtBackend`, or `PerDeviceAssistancePolicy` outside `motion/adapter/` and `trip/assistance/` |

## 2. Numerical Parity Verification

Command executed:
`PYTHONPATH=. .venv/bin/python android/app/motion/adapter/verify_parity.py`

Observed output:
`Android-Python golden parity VERIFIED: encoded=[12, 0, 98, 0, 0, 0], decoded=[2.4000000000000004, 0.35000000000000003]`

## 3. Conclusion

The preprocessing contract (`MotionWindowAdapter`) and runtime wrappers exist and pass unit/parity checks, but **no live runtime path feeds `TripMotion` IMU pairs into LiteRT inference**.

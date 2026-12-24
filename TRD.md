# AeroNavis | Technical requirements

These are proposed contracts for the [product requirements](PRD.md). Thresholds require validation before release.

## 1. Android acquisition

Use Kotlin, Compose and a user-started location foreground service during guidance. Request coarse and fine location together where required. Check precise permission and location services before starting from a visible activity. Declare the location service type, FOREGROUND_SERVICE and FOREGROUND_SERVICE_LOCATION as applicable. Provide a persistent notification with Stop, handle notification permission separately and stop on revocation. Avoid background location for this flow.

Request accelerometer and gyroscope events at 10,000 μs intervals. Measure achieved rate, jitter, saturation and gaps. A 100 Hz request needs no high sampling rate permission. Observe GnssStatus, used-in-fix counts and signal distributions. Report IRNSS observations when present. Raw measurements, barometer and NavIC are optional.

Use SensorEvent.timestamp and Location.elapsedRealtimeNanos on the elapsed realtime clock. Keep acquisition and arrival times separately. Process in timestamp order with a bounded reorder buffer. Discard duplicates, reject stale samples and count losses. Apply delayed fixes at their measurement epoch with buffered replay or reject beyond the buffer. Reset history on reboot. Never integrate through a long gap as if acceleration stayed constant.

## 2. Alignment and propagation

Define vehicle axes forward, left, up. Use a local east, north, up frame anchored at a trusted WGS84 fix. Convert via Earth-centred coordinates and transform covariance on origin changes. Keep angles in radians and distances in metres.

1. At rest, check variance over an initial five seconds. Estimate gyro bias and gravity direction. Reject movement. Gravity leaves yaw unresolved and accelerometer bias partly unobservable.
2. Use known mount geometry or consistent straight acceleration and braking with reliable GNSS course and speed changes to resolve phone-to-car yaw. Verify direction, reverse motion and residuals. Do not enable car constraints on an unknown mount. Recheck after handling.
3. Rotate corrected specific force into the navigation frame and add local gravity once. Integrate using measured time steps. Normalize the attitude quaternion. Propagate the covariance with discretized process noise covering measured sensor noise and bias walks.
4. Nominal state contains position, velocity, unit quaternion and two three-axis biases. Error state contains five three-vectors including a small rotation. Inject corrections, reset attitude error with its covariance Jacobian and check symmetry and positive semidefiniteness. Fail closed on nonfinite state.

## 3. Updates and output

For each fresh GNSS observation use available dimensions only. Convert reported uncertainty to a tested noise model with conservative floors. Android horizontal accuracy is a 68% radius estimate. It is neither a per-axis standard deviation nor a 95% bound. Gate innovation ν with νᵀS⁻¹ν against a preselected chi-square threshold for the observed dimension. Test correlated errors and consecutive rejections. Course near rest is unreliable.

Use soft lateral and vertical zero-velocity constraints at the vehicle reference point, accounting for the phone offset and angular rate. Increase noise or skip on slip, rough roads, poorly modelled turns or mount changes. Do not infer zero forward speed from quiet IMU alone.

For horizontal covariance P_EN, the Gaussian reference ellipse has squared Mahalanobis radius 5.991. A conservative enclosing circle uses r = √(5.991 × λmax(P_EN)) metres. Test empirical coverage after all corrections. Inflate for unmodelled error using calibration data only. Suppress numeric confidence outside validated conditions. Map uncertainty and multiple roads need separate ambiguity checks.

## 4. Optional learning experiment

Start with causal 200 × 6 vehicle-frame windows at 100 Hz, only after validated resampling and alignment. Reject incomplete windows. Compare PyTorch TCN prediction of forward speed change and uncertainty against integration and a learned constraint-noise model. Constant speed is unobservable from acceleration alone. Anchor changes to a trusted initial speed and carry its uncertainty.

Overlapping windows and propagation share IMU noise. Do not inject outputs as independent velocity fixes. Evaluate a correlated process model or constraint weighting offline first. Compare exported LiteRT CPU float and representative-data INT8 runs on identical sequences. Use a dedicated worker, bounded queue and timeout. Missing model, delegate failure, late result or unsupported device must leave the validated baseline available.

## 5. Performance budgets

| Measure | Proposed acceptance on each supported tier |
|---|---|
| Cold launch, process absent, installed pack | p95 ≤ 1 s to usable controls and ≤ 2 s to labelled local map |
| Local search and routing | p95 ≤ 250 ms for indexed search and ≤ 2 s for a 20 km urban route or reroute |
| Normal guidance | ≥ 20 pose publications/s when inertial tracking is valid, ≥ 30 rendered frames/s while moving, p95 sample-to-display age ≤ 150 ms |
| Optional TCN | p95 ≤ 15 ms per window including input preparation and output readback. Report initialization separately. |

Use release builds, ≥ 50 cold starts and ≥ 50 queries of each kind per tier. Record device, OS, pack size, battery, ambient temperature and cache state. Report cold GNSS time to first accepted fix separately with and without assistance. Do not hide it behind splash screens. Trace main-thread stalls, memory peaks and dropped frames. Defer downloads, 3D and model warmup. Open indexes lazily and read visible tiles first.

At severe thermal status drop 3D and inference, reduce rendering toward 15 FPS and recheck sensor timing. Pause guidance if the validated timing envelope fails. Resume only after sustained recovery and fresh alignment checks. Report degraded intervals separately.

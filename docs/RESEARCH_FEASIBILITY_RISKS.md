# AeroNavis | Evidence and field validation

## Decisions supported by research

| Finding | Consequence |
|---|---|
| [Android Location](https://developer.android.com/reference/android/location/Location) exposes fix time and estimated accuracy. [Sensor delivery](https://developer.android.com/develop/sensors-and-location/sensors/sensors_overview) varies by device. | Measure latency and actual event rate. A callback, signal count or advertised chipset is insufficient evidence of a usable position. |
| [AI-IMU Dead-Reckoning](https://arxiv.org/abs/1904.06064) studies learned covariance adaptation. [Learning Car Speed](https://arxiv.org/abs/2205.07883) explores inertial speed prediction. | These motivate experiments. Neither validates this phone, mount, route or outage duration. Pedestrian datasets can test tooling but cannot establish car accuracy. |
| [GraphHopper upstream](https://github.com/graphhopper/graphhopper) identifies offline mobile routing as unsupported. | Benchmark a pinned graph reader against an alternative on Android before selecting an engine. Do not assume today's Java release works on device. |
| [OSM tile policy](https://operations.osmfoundation.org/policies/tiles/) prohibits bulk offline downloads from the public raster service. [OSM licensing](https://www.openstreetmap.org/copyright) covers data attribution and obligations. | Use permitted extracts or contracted distribution. Review derived database sharing and offline credit requirements. |
| Google documents [3D modes](https://developers.google.com/maps/documentation/maps-3d/android-sdk/map-modes) and [Android prerequisites](https://developers.google.com/maps/documentation/maps-3d/android-sdk/setup). [Platform terms](https://cloud.google.com/maps-platform/terms) §3.2.3 and [service terms](https://cloud.google.com/maps-platform/terms/maps-service-terms) constrain use. | Verify the actual agreement before release. Do not promise offline Google imagery, universal coverage or use alongside MapLibre. |

## Why a fixed drift promise fails

A residual forward acceleration bias of 0.02 m/s² integrated for 60 s gives 36 m of error even with perfect starting speed. A 1° heading error over 1 km gives about 17 m of lateral error. These illustrative calculations ignore other errors. Parallel roads may be closer. A wrong exit matters even when average distance error looks small.

## Field protocol

1. Freeze the supported phone, OS, region, mount and speed combinations. Include entry-level, mid-range and high-end devices. Start with a ten-hour pilot for debugging. Determine the final independent trip count from pilot variance and desired confidence interval width before opening the test set.
2. Use synchronized independent RTK/INS with documented uncertainty, antenna offset and clock alignment. Verify tunnel reference quality against surveyed control points or another independent system. Mark reference gaps unscored and publish their duration. A second consumer phone and the input GNSS stream cannot certify accuracy.
3. Split by drive, driver, route and device before windowing. Keep calibration separate from final evaluation. Mask all satellite-derived input including speed, course, fused-provider leakage and future smoothing for 10, 30, 60 and 120 seconds. Compare against GNSS-only, constant velocity, filter alone, filter with car constraints, and optional learned assistance.
4. Cross network enabled and blocked with healthy, reflected, absent and recovering fixes. Replay identical timestamped traces with network toggled. Require identical guidance decisions and pose agreement within 0.1 m on the same build and device. Then run paired physical drives, including offline cold starts. Record actual satellite availability separately from airplane mode.
5. Include stops, reverse, forks, flyovers, parallel roads, genuine tunnels, garages, stale maps, mount shifts and heat. Use a passenger operator or closed course. Never induce radio interference. Repeat across days. Keep simulated and real results separate.
6. Report median, p95, maximum, RMSE, along-track and cross-track errors before and after matching. Report false snaps, incorrect instructions, time to pause, time to recover, first-fix time, tracking availability and paused seconds per trip. Bootstrap 95% intervals by independent trip, broken down by device and condition. No pooling away failed groups.

## Proposed gates, all unmeasured

| Gate | Decision rule |
|---|---|
| SM-1 recovery | p95 correction under 2 m for routine recoveries, measured between predicted and corrected positions at the same epoch before animation. Report large resets separately and in the overall distribution. |
| SM-2 outage | For 60 s moving trials covering ≥ 100 m, target p95 endpoint horizontal error below both 5% of reference path length and 20 m. For shorter or stopped trials target p95 ≤ 5 m. Include initial error. Also report change in error vector since loss to isolate drift. |
| Confidence | Measure fraction of reference points inside displayed bounds and distribution of bound sizes. For a claimed 95% bound require a one-sided 95% lower confidence limit ≥ 95% per supported group. Suppress claims when underpowered. |
| Availability and safety | Target ≥ 95% guided time during good fixes and ≥ 90% during the first 10 s of eligible short outages. Denominator includes pauses and missing output. Any observed wrong turn instruction during ambiguity blocks release for that condition. |
| SM-3 reliability | Zero crashes in the planned 30-minute trials. Record run count, energy per hour, heat, missed samples and failures. No inference of zero future risk. |
| Model | Require lower paired p95 endpoint error with a trip-level confidence interval excluding zero improvement, no worse false guidance or coverage, and compliance with [latency budgets](TRD.md). Otherwise omit the model. |

Score shadow estimates through the entire mask even if the UI pauses. Count absent estimates as failures for horizon qualification. Evaluate every shorter duration before extending a horizon. Publish the longest passing interval per condition, including zero. A passing endpoint result never overrides a live ambiguity warning.

## Risk owners

Sumit owns mount slip, false recovery and covariance checks. Khushi owns label quality, leakage and quantization regression. Rudraabhishek owns graph compatibility, thermal degradation, storage recovery and provider isolation. Record evidence and unresolved failures with the release decision.

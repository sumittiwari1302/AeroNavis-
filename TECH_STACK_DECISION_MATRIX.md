# AeroNavis | Technology decisions

Choices are provisional until the [validation gates](RESEARCH_FEASIBILITY_RISKS.md) pass.

| Area | Candidate and rationale | Trade-off or rejection test |
|---|---|---|
| Android | Kotlin, Compose, Material 3, coroutines and MVVM separate lifecycle from trip state. | Test process restart, permission loss and sustained frame pacing before adding native code. |
| Sensors | SensorManager and LocationManager provide timestamped inputs. Review [permissions](https://developer.android.com/develop/sensors-and-location/location/permissions) and [foreground service types](https://developer.android.com/develop/background-work/services/fgs/service-types). | Prefer observed capability over device branding. GNSS-only fallback without stable IMU. |
| Estimator | Kotlin error-state EKF with soft car constraints. See [quaternion error-state treatment](https://arxiv.org/abs/1711.02508). | Validate frame conventions and covariance first. Compare invariant filtering only if failure analysis justifies it. |
| Learning | PyTorch experiments and bundled LiteRT CPU baseline if promoted. | Benchmark float and INT8 conversion on actual devices. No required runtime network or accelerator. |
| Renderer | MapLibre Native with Compose integration and a proven local tile source. | Demonstrate fully local labels, sprites, attribution and low memory. Test native view interop if wrapper lacks needed APIs. |
| Routing | Compare a pinned GraphHopper reader with a native engine such as Valhalla using prebuilt regional data. Selection open. | Java compatibility and maintenance versus native packaging, memory and ABI support. Neither assumed supported. |
| Search and history | Local indexed names and Room summaries. | More storage than online lookup. Expose geographic and language limits. |
| Satellite imagery | Optional Google Maps 3D SDK feasibility track. | Requires network, licensing review and device checks. No impact on local launch. |
| Services | Static signed pack distribution. Public information pages can use static hosting. | A form needs a protected endpoint. Defer account systems, remote inference and telemetry APIs. |

## Engine selection experiment

Prepare equivalent small-city and large-region packs from the same dated extract. Record compiler, reader, profile, licenses and format versions. Test fresh install without a warm cache, route across region edges, one-way streets, forbidden turns, roundabouts, disconnected roads, missed turns and cancellation. Compare peak memory, installed size, route latency and maneuver correctness on the lowest supported device. Reject crashes, online dependencies, illegal maneuvers and incompatible updates. If both fail, narrow the test region or delay guidance. Retain browse-only operation.

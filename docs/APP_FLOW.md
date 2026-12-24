# AeroNavis | Driver journeys

## Prepare a region while parked

1. Open directly to the local map or **Choose region**. Show coverage, version date, download size and space needed to install. No location request for browsing.
2. Download over HTTPS or import a signed pack. Pause and resume interruptions. If storage or verification fails, keep the working version and explain how to retry.
3. Confirm **Ready offline** only after checking roads, labels, local search and a sample route. Offer a test with network access disabled.
4. Search by local place name or select a pin. Disambiguate duplicate names by locality. Show a preview with start, destination, distance and maneuvers. If the trip leaves coverage, identify the missing area. Never bridge a gap with a straight line.
5. If approved and online, offer **Explore in 3D** while parked. Explain connectivity and provider use. Cancel or failure returns to the saved preview. Hide the action when unavailable by design.

## Begin guidance

Request precise location on **Start guidance**. If denied, approximate or disabled, keep the preview and offer Settings on request. A manual pin cannot authorize live guidance. Wait for reliable fixes. If the gyro is missing, explain that satellite-only guidance will pause on signal loss.

With the phone mounted, ask for five seconds at rest. Retry after movement. When satellite guidance starts, verify alignment automatically during suitable driving. No manual alignment task while moving. If the mount changes, suspend inertial assistance until rechecked while parked.

## Example journey through a tunnel

| Event | Driver sees | System action |
|---|---|---|
| Mobile data drops | Offline map ready | Continue normal local guidance with good fixes. |
| Fixes become inconsistent | Weak satellite signal | Reject implausible jumps. Keep the current route. |
| Fixes stop with validated tracking | Estimated position, time since reliable fix | Expand uncertainty and check every upcoming maneuver. |
| Two exits become plausible or tracking expires | Position uncertain. Follow road signs. | Hide the live arrow, mark the last reliable point with age and pause directions. |
| A reflected fix appears on a frontage road | Checking position | Keep rerouting suspended. |
| Reliable fixes agree again | Guidance resumed or Route updated | Re-anchor if needed and recompute from the verified road. |

If network access returns first, the positioning state is unchanged. If sensors stall, heat limits tracking or permission is revoked, explain the specific reason and pause affected functions. After process death restore the plan only with permission and a valid pack. Require new position and mount checks.

## Finish

Stop from the notification or map. Cancel route jobs, unregister sensors and release the service. Show tracked distance, estimated portion, untracked time and outage duration. Distinguish save failure from trip completion. Offer Delete history. Never request feedback while driving.

# Trip lifecycle and local routing

[Issue #6](https://github.com/sumittiwari1302/AeroNavis-/issues/6) · AN-006 · M0 · [FR-005](../../PRD.md) · Car MVP · Proposed interface v1

A manual start answers “What route would I take from here?” Only a fresh, trusted vehicle position can start guidance. The same verified local files support both operations in airplane mode.

## State and ownership

```mermaid
stateDiagram-v2
    [*] --> Browse
    Browse --> Planning: ManualPreview
    Planning --> Planning: Replace request
    Planning --> Preview: Current route succeeds
    Planning --> Browse: Cancel or fail
    Preview --> Preview: Start denied or location disabled
    Preview --> Planning: Edit plan
    Planning --> Stopped: Stop
    Preview --> Stopped: Stop
    Preview --> Acquiring: Explicit Start passes service checks
    Acquiring --> Guiding: Fresh position and live route accepted
    Acquiring --> Preview: Live start fails with usable plan
    Guiding --> Paused: Ambiguity or tracking limit
    Paused --> Guiding: Reliable recovery on route
    Guiding --> Replanning: Confirmed departure
    Paused --> Replanning: Confirmed departure after recovery
    Replanning --> Guiding: Current live route accepted
    Replanning --> Paused: Failure or lost reliability
    Replanning --> Replanning: Newer confirmed departure
    Acquiring --> Stopped: Stop
    Guiding --> Stopped: Stop
    Replanning --> Stopped: Stop
    Paused --> Stopped: Stop
    Stopped --> Browse: New session
```

The diagram shows ordinary transitions. Three rules override every arrow. Loss of the pinned files returns to Browse with a region error. Process death discards the session. Permission revocation during service use stops tracking immediately. See the recovery table below.

The Android shell holds one in-memory coordinator across rotation. It owns browsing, previews and the verified region lease. On explicit Start from a visible activity, the location foreground service takes ownership of the trip, lease, sensors and live route jobs through the same coordinator. Only one owner can issue work at a time. Follow the [Android service requirements](../../TRD.md), including a notification with Stop. A failed service launch leaves the shell in Preview with a reason. Browsing never starts the service.

Serialize commands, permission changes, storage failures and completions at the coordinator. Workers compute off that path. Publish one immutable latest snapshot per accepted change via a read-only StateFlow. Include revision, phase, trip ID, pending request ID, region pin, permission, planned endpoints, accepted route identity, live pose if available, fix state, guidance state, last reliable time, eligible maneuver and failure. Increment revision within the session. A new collector receives the latest complete snapshot. Never replay Start, a spoken cue or a route callback on subscription. Release superseded geometry after readers detach.

## Commands and correlation

[Examples](examples.json) use synthetic opaque IDs and WGS84 points in [longitude, latitude] degrees. Validate finite coordinates and ranges. Keep the [pose schema](../navigation/POSE_MEASUREMENT_AND_GUIDANCE.md) ENU origin in its own latitude-first order. Convert a trusted pose using its anchor and retain its monotonic timestamp. Never copy a planned coordinate into the pose.

Each command carries a unique request ID, trip ID, region pin and current permission snapshot. The shell allocates a new opaque trip ID for a planning session. Never reuse IDs after stop or restart. The pin is the pair (region_id, version) referencing one verified [region_version](../../database/DATABASE_SCHEMA.md) and its manifest digest. Only Browse and cold Restore can start without a pin. A Stop still names the original pin if files disappear. Check OS state again at execution. Permission is UNKNOWN, DENIED, APPROXIMATE or PRECISE with a separate location_enabled flag.

| Command | Input and effect |
|---|---|
| Browse | Resolve a verified installed region or show Choose region. Search the pinned local index, show locality for duplicate names and accept a selected result or map pin. No permission prompt. |
| ManualPreview | Submit planned start and destination from Browse, Planning or Preview. Reject invalid inputs. Replace the previous plan and route work. Return a visual route only. Editing during guidance requires Stop first. |
| Start | Require the current preview request ID. Ignore double taps after transition. Request access only here. Denial, approximate access or disabled location preserves the preview. With precise access and location enabled, start the service, repeat parked mount checks and wait for fresh consistent fixes. Route again from the accepted live position to the selected destination under a fresh request ID. Only this live result can enter Guiding from Acquiring. |
| Reroute | Service only. Require a reliable fix sequence confirming departure and an unambiguous road. Submit the current live start and unchanged destination. Suspend previous cues while pending. A failed reroute stays paused until revalidated or retried. |
| Cancel | Target a pending route request by ID. Ignore a stale target. Return to Browse for manual planning, Preview for acquiring with a valid plan, or Paused for rerouting. Release service resources when returning to Preview. |
| Stop | Map or notification, scoped to the active trip. Always allow stopping regardless of permission. Ignore repeated stops and notifications naming an old trip. |
| Restore | Reattach to a surviving owner by trip ID or begin a fresh Browse session after process loss. Never promote a UI snapshot to service state. |

## Local router contract

Submit the command correlation fields, purpose (PREVIEW, LIVE_START or REROUTE), CAR profile, origin, destination and the same read lease. A live origin includes pose timestamp_ns in elapsedRealtimeNanos. A manual origin has no pose timestamp. Router output echoes trip_id, request_id and pin. Keep one pending route slot per trip. Control commands have their own IDs and do not take that slot.

1. Before dispatch, install the pending identity and purpose. On replacement, invalidate the previous slot **before** signalling cancellation. Workers retain their own read handles until finished.
2. On every completion, including errors, match the pending trip, request, pin and allowed phase. Drop mismatches and duplicates without changing displayed state. Dispose of their output. Check lease health again. For live results, recheck service ownership, precise access, fresh reliable position and consistency with the proposed route origin and road. If the vehicle moved to a conflicting road, discard the result and wait for a new reliable request.
3. Consume the matching slot once. Publish geometry, maneuvers and distance together or publish one failure. A current failure cannot reactivate an older live route. Keep the original manual plan separate for a return to Preview. On Stop invalidate the trip and silence cues first, cancel work, unregister sensors and location listeners, detach readers, release leases after use and end the service. Summary storage follows [retention rules](../../database/DATA_LIFECYCLE.md) independently of successful teardown.

### Results and cue timing

OK carries a local geometry_ref scoped to the trip, request and pinned version. It resolves to an ordered WGS84 polyline while leased. Validate legal directed car edges, turn restrictions and [whole-line coverage](../../coverage/README.md). Reject disconnected paths. distance_m is finite nonnegative distance along the route. Maneuvers are ordered by sequence starting at zero. Each has an action and a nondecreasing at_m offset from the route origin within distance_m. The final ARRIVE is at distance_m. A preview lists maneuvers without triggering prompts.

Compute remaining distance from matched progress along this route. For plausible progress [lo, hi], the distance interval to the next action is [at_m − hi, at_m − lo]. Compare every credible road's action and timing against the same validated cue window using fresh progress at delivery time. If the interval straddles the decision, timing is unvalidated or alternatives disagree, withhold the cue and pause. For example, progress 390–410 m around a 400 m turn yields −10 to 10 m. Never announce that turn as certain. Discard passed cues and suppress repeats by trip, route request, sequence and cue stage. Recheck eligibility before playback. No fixed lead time or speed is assumed.

Apply [#4 guidance states](../navigation/POSE_MEASUREMENT_AND_GUIDANCE.md) independently of route success. Only GNSS_GOOD can authorize ACTIVE. Degraded or bounded estimates permit CAUTION solely for shared, timing-compatible actions within a validated horizon. Otherwise use PAUSED. UNAVAILABLE always pauses. Hide the live arrow when position is unknown and show last reliable age if known. Never reroute from an estimate. Network changes have no effect on these gates.

| Non-OK status | Required behavior |
|---|---|
| OUTSIDE_COVERAGE | Identify the missing area or first uncovered segment. Invite a different plan or region. Never bridge a gap. |
| NO_PATH | Covered endpoints with no legal car path. Allow editing. |
| REGION_MISSING / REGION_INVALID | Missing files or failed verification. Invalidate readers and offer local repair or region selection. |
| CANCELLED | No geometry or cues. A cancellation acknowledgement after invalidation has no UI effect. |
| UNSUPPORTED_DEVICE | Identify the unavailable capability. Retain supported local functions. Missing gyro alone allows satellite-only guidance with a warning and immediate pause on loss. |
| INVALID_INPUT / ROUTER_ERROR | Explain invalid endpoints or local engine failure and offer correction or retry. Never fall back to a remote service. |

## Recovery and integration

| Event | What survives |
|---|---|
| Rotation or UI recreation | Reattach to the surviving owner. Keep its pin, route and pending work. No second service or new route job. |
| New pack activated | Existing readers keep their original version, including reroutes. Only new sessions acquire the new pointer. Defer removal until readers release. |
| Pinned storage lost | Invalidate outstanding work, stop guidance, hide unusable geometry and release resources. Reverify a replacement and plan again under a new trip ID. Never silently switch versions. |
| Permission revoked during service use | Stop service, clear the live route and invalidate live work. Return the lease to the shell for a valid in-memory manual preview if available. Otherwise release it and return to Browse. Require explicit Start again. |
| Process death or reboot | Reconcile verified packs. The [storage design](../../database/DATABASE_DESIGN.md) keeps endpoints and progress in memory. No automatic plan restore is available in this MVP. Return to Browse, request fresh endpoints and repeat Start, position and mount checks. Never recover guidance from history, a saved arrow or notification. |

The conditional restore in [driver journeys](../../APP_FLOW.md) would require an approved plan source, permission and a valid pack. This contract adds no durable trip data. See [review walkthroughs](REVIEW.md) for #8 shell ownership, #14 router checks, #15 rendering and #24 pack integration.

# Offline trip coordination · #49

The main screen uses a verified local region. The debug **Preview routes** flow uses the installed signed pilot. A preview fixes the destination and pack identity. Service GPS callbacks supply the live start. Spoken directions are opt-in.

## Confidence and turn timing

The coordinator checks the previous observation against elapsed realtime when a callback arrives, including callbacks delivered after the outage deadline but before the service watchdog runs. During recovery, it keeps the last reliable marker historical and removes the turn, translation and distance. Three distinct accepted recovery observations and an unambiguous road match are required to resume exact guidance.

On mapped approaches, the preview uses the next selected route edge at a branching junction. The provisional lead distance is four seconds of measured speed clamped to 15–80 m, with a minimum approach speed of 1.5 m/s. The displayed distance stays tied to the current approach. Once previewed, slowing down does not switch the instruction back. At the junction the same announcement index suppresses a repeat. These thresholds still require field evaluation. No heading or turn direction is synthesized when the pack lacks one.

Android speech is scoped to the active foreground trip. A native queue submission is acknowledged only after the engine signals utterance start. Losing audio focus cancels speech independently of routing. Expired position, a changed cue or a paused journey also cancels playback. The history of spoken steps is in memory and scoped to each route request.

## Ownership and cancellation

```text
PreviewModel ── owns catalog and preview lease
  │ visible Start + precise GPS + unchanged request, region, version and digest
  └── second lease ──► TripController (one process-local trip ID)
                         │
TripService ── GPS listener + watchdog ──► TripCoordinator (main dispatcher)
                                            ├── one estimator after fresh fix
                                            ├── pose → road hypotheses → policy
                                            ├── one pending ticket → local worker
                                            │     └── checked reply → control dispatcher
                                            └── Journey StateFlow → UI observers

Stop / access loss / service destruction
  clear owner and cues → invalidate ticket → cancel jobs → detach listener and timer
  → join workers off main → close trip lease → allow catalog close after preview exits
```

A replaced ticket loses its slot before cancellation. The worker can finish reading its pinned graph even if cancellation is delayed. A completion needs the pending ticket, matching trip, request, pack, start and destination, current access, and a fresh origin and latest position. A change of matched road invalidates in-flight work. The first departure suppresses cues. Three distinct reliable observations on the same off-route road permit a reroute. A failed route clears geometry and instructions. The same uninterrupted position cannot trigger a retry loop.

The UI can subscribe again without starting another estimator or route. The service uses `START_NOT_STICKY`. After process loss the controller starts in Browse and ignores old service IDs. A new Start checks permission and obtains a separate lease and a fresh fix sequence.

## Reproduce

From `android/` on macOS with cached dependencies, run

```sh
./gradlew --offline --configure-on-demand :trip-coordinator-tests:test :feature:preview:test
./gradlew --offline --configure-on-demand :trip-coordinator-tests:offlineTest :feature:preview:offlineTest
```

The test project compiles the app controller, estimator, coordinator and debug adapter with the Kotlin core sources on the JVM. The offline tasks run JUnit inside macOS sandbox-exec with network operations denied. Gradle offline mode alone only limits dependency retrieval.

## Redacted journey trace

Observed in `previewWrongTurnRecoveryStopAndRestart` using the signed synthetic pilot imported into a temporary Room catalog. Letters identify fixture nodes. Trip IDs, coordinates and absolute times are omitted.

| Event | Expected | Observed |
|---|---|---|
| Manual B → A preview, approximate access | Preview only | READY, Start rejected |
| Precise Start, attach twice | One owner waiting for GPS | ACQUIRING, second attach rejected |
| Three fixes at C | Route from live origin | LIVE_START, GUIDING on C → A |
| D twice plus one duplicate timestamp | Silence, no reroute yet | PAUSED, instruction cleared |
| Third distinct D, reattach observer during held calculation, another D | One replacement | Same REROUTING stream, one REROUTE, GUIDING on D → C → A |
| Three seconds without GPS, then C three times | Pause and revalidate | POSITION, silent for two fixes, GUIDING on third |
| A and manual Stop | Arrive, detach and release | ARRIVED then STOPPED, route cleared, lease closed |
| Fresh controller and new preview | Reject old callbacks, reacquire | New ID and lease, ACQUIRING until fresh C fixes, GUIDING, access revocation stopped trip |

Four additional blocked-network tests cover mismatched identities, completion after Stop with a worker that ignores cancellation, superseded rerouting, invalid or unmatched fixes, missing pack, route failure and expired origin. All five journey tests and nine preview tests passed with network denied.

## Limits

Rotation and process loss are modeled by observer reattachment and controller replacement on the JVM. Android lifecycle, foreground service startup, OS permission prompts and real GPS still need device verification. The pilot has labelled tile positions and directed graph edges, without surveyed road geometry. Its debug adapter matches only near synthetic junctions and pauses between them. The GPS-only path provides no inertial fallback. This fixture cannot establish road accuracy, maneuver timing or driving safety.

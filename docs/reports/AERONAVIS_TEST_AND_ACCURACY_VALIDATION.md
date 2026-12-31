# Test and accuracy validation

## Phase 6 guidance and position confidence

### Junctions, voice and recovery checks

At a controlled four-way intersection, `SignedIndiaPackTest.fourWayJunctionPreviewsOnlyTheSelectedExitAndSuppressesStaleTurns` initially saw “Continue on the current road” 22.2 m before the selected turn. The new test checks the selected exit on approach, braking, keeping the correct distance to the junction, one announcement index through the intersection and removal of the turn after passing it. The [coordinator notes](../../android/app/trip/coordinator/README.md) describe the provisional timing assumptions.

Use the isolated debug install described in Phase 5 below. Run stationary with the device unlocked. The audio tests attempt short local speech and a competing focus request. They never change the volume. The GPS test consumes real non-mock fixes and intentionally withholds samples from the estimator for two periods of at least 3.1 seconds. It neither changes the system provider nor measures reception in a real tunnel.

```sh
runner=org.aeronavis.app.journey.test/androidx.test.runner.AndroidJUnitRunner
suite=org.aeronavis.app.OfflineMapDeviceTest
adb -d shell am instrument -w -e audio true -e class "$suite#nativeSpeechStopsWhenConfidenceDrops,$suite#nativeSpeechStopsOnFocusLoss" "$runner"
adb -d logcat -d -s JourneyAudioTest:I
adb -d shell am instrument -w -e journey recovery -e class org.aeronavis.app.JourneyDeviceTest#repeatedRecoveryFromLiveSamples "$runner"
```

The V2153 passed another live stationary continuity run in 93.832 s with 31 new Android reports and 31 new app deliveries. The initial repeated recovery test timed out waiting for a qualifying initial fix despite 96 deliveries. The 10 m reported horizontal accuracy limit was retained. This separate check requires more than the presence of callbacks.

### Phase 6 follow-up on 2027-01-01

On the V2153 (Android 14), the next stationary recovery attempt timed out with zero fresh samples. A later run passed both cycles in 28.241 s, with 18 app deliveries. A repeat passed both cycles in 41.760 s with 30 new deliveries. Each cycle deliberately withheld real observations, verified that the estimator withdrew exact maneuver authority and checked that it recovered only after three distinct qualifying fixes. These are controlled gaps in the estimator input. No natural satellite outage was measured.

The first speech checks timed out waiting for playback. Later runs confirmed both the engine start callback and active Android navigation audio. A focus request alone, even from another UID, failed the one-second interruption check. A diagnostic trace recorded focus gain without a preceding loss callback. The separate instrumentation APK now requests transient focus and starts a 1.5 s silent media track. The receiver is restricted by android.permission.DUMP and is absent from the app. The first version of the standalone receiver failed to load Kotlin Intrinsics. The corrected version runs without that dependency in its separate process. Its first successful stop took 154 ms. The paired rerun passed both tests in 19.712 s.

| Controlled interruption | Last fix to observed playback | Interruption request to observed stop |
|---|---:|---:|
| Weak GPS | 562 ms | 69 ms |
| Competing media playback | 493 ms | 141 ms |

Times include polling and dispatch. Android reported stream volume muting during an earlier run. No microphone or volume changes were used. Playback events do not verify acoustic audibility, pronunciation or behavior with every competing app. Mere focus requests without active playback remain a device-specific limitation.

The final isolated UI rerun initially failed the history-off precondition. The dependent reopen check had no summary to load. After resetting only the disposable test sandbox, the unchanged tests passed the controlled search, paused recovery, arrival and save journey (25.011 s), restart and Room consent checks (3.036 s), and real-service activity recreation with history off (11.679 s). Use a fresh test sandbox and stop if a prerequisite fails.

The final Gradle run passed debug, instrumentation and unsigned release assembly, 37 blocked-network coordinator checks, the host audits and 360 XML test executions (261 distinct cases, no failures or skips). Eight lint reports were clean and both APK baseline checks passed. The delayed-fix test now repeats the gap and independent recovery sequence three times.

### Earlier Phase 6 results

The new `TripCoordinatorTest.delayedFixAfterDeadlineWithdrawsCueBeforeWatchdogRuns` initially failed with `expected PAUSED but was GUIDING`. The sample timestamps were two seconds apart, but the newer observation arrived three seconds after the previous fix. The quality machine had entered recovery while the coordinator retained the prior cue. TripCoordinator now checks elapsed time at delivery, clears the prior guidance and checks the estimator's authority again after sensor processing. The test verifies that a duplicate cannot advance recovery, the last marker stays historical and guidance resumes only after three independent fixes.

The trip owns the local speech choice and the last accepted route and announcement index. `spokenCueSurvivesReattachmentAndExpiresWithoutServiceTick` checks wrong route and step rejection, duplicate suppression and expiry. SpokenGuidance checks for continuing authority during playback. These are software checks of announcement eligibility. See the device follow-up above for playback timing and interruptions.

On the V2153 running Android 14, the isolated Phase 5 save command below passed in 24.187 s with an added 3.1 s observation gap. The controlled replay verified Position unavailable, Verifying GPS recovery, withheld guidance, recovery on the third fix, arrival and summary. The two restart and Room checks passed in 3.253 s. The separate real-service lifecycle command passed in 11.916 s without the optional sustained flag. This run does not measure physical GNSS recovery or driving accuracy.

The initial Gradle run passed debug, instrumentation and unsigned release assembly, 36 coordinator offline tests, the host audits and 359 XML test executions (260 distinct cases, no failures or skips). Eight lint reports were clean after replacing an unobserved Compose state read with the collected trip ID. Both APK baseline checks passed. The existing host JVM native-access warnings remain.

## Phase 5 navigation journey • trip lifecycle

Live guidance used the GPS test notification. Browse omitted the reason for a failed service launch, and the completion screen labelled every finished trip as stopped. TripService now identifies active guidance. TripController retains launch failures until dismissal and passes interruptions through TripCoordinator to LocalHistory and the completion screen. A confirmed arrival takes precedence over a later interruption.

TripCoordinatorTest covers failure before attachment, late attachment rejection, one completion on access loss and preservation of arrival during cleanup. The Android 36 host build passed debug, unsigned release and debug instrumentation assembly, the coordinator offline suite (34 tests), device and privacy host audits, Gradle test and lint. Gradle XML recorded 357 executions across 258 distinct test names with zero failures, errors or skips. Eight lint reports contained no findings. Both APK baseline checks passed. The temporary SDK warned about missing platform-tools package metadata and desktop SQLite warned about JVM native access.

On 2026-12-31 the V2153 (Android 14) passed both TripServiceDeviceTest checks for history access and notification stop after activity recreation (5.663 s). With airplane mode enabled and Wi-Fi off, all four OfflineMapDeviceTest checks passed (19.572 s) using the signed Delhi lab pack and `-e liveJourney true`. These cover map and route rendering, controlled rerouting and arrival, launch failure dismissal and an interrupted trip summary. The test injects access loss into the controller. It does not validate a real satellite outage or a physical drive. Airplane mode was restored to off.

The separate `foregroundServiceReceivesLiveGps` test with `-e liveGps true` timed out twice waiting for a fix after 120 seconds per attempt (TripServiceDeviceTest.kt:57). During the second attempt Android reported location enabled, the GNSS provider started and an active one-second high-accuracy request for AeroNavis. From about nine seconds into that attempt through cleanup, the system GNSS report count stayed at 637 and the app location count stayed at two. Android logged listener removal.

The third attempt passed with the same timeout and airplane mode off. The instrumented test ran for 5.998 s. Android GNSS reports increased from 637 to 638 and AeroNavis location deliveries from two to three. The provider stopped after cleanup. This verifies a live GPS callback on the V2153. It does not establish the cause of the earlier timeouts, positioning accuracy, sustained tracking or mounted-car performance.

### Phase 5 extended device checks

The opt-in debug package `org.aeronavis.app.journey` isolates the test pack, permissions and Room database. Use a fresh isolated install with the signed Delhi lab directory. Never run the history-writing test on a user's normal installation. From `android/` run these in order with a single unlocked test phone connected.

```sh
./gradlew -PosmLabDirectory="$LAB" -PisolatedJourney=true :app:assembleDebug :app:assembleDebugAndroidTest
adb -d install -r -t app/build/outputs/apk/debug/app-debug.apk
adb -d install -r -t app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk
runner=org.aeronavis.app.journey.test/androidx.test.runner.AndroidJUnitRunner
suite=org.aeronavis.app.JourneyDeviceTest
adb -d shell am instrument -w -e journey save -e class "$suite#searchPreviewArriveAndSave" "$runner"
adb -d shell am force-stop org.aeronavis.app.journey
adb -d shell am instrument -w -e journey reopen -e class "$suite#reopenAfterRestartAndDelete,org.aeronavis.app.HistoryDeviceTest" "$runner"
adb -d shell am instrument -w -e journey live -e class "$suite#realServiceSurvivesRecreation" "$runner"
adb -d shell am instrument -w -e journey live -e sustained true -e class "$suite#realServiceSurvivesRecreation" "$runner"
```

On the V2153, the test imported a signed pack through IndiaRegionController, selected it in Browse, searched Punjab Bhawan and Copernicus Marg, and checked the 35 m preview. The controlled run replaced service launch with a trip attachment and supplied six timed road-point observations to TripController. It confirmed the selected route, arrival, the completion screen after Stop and one saved Arrived summary (19.479 s). A fresh process displayed the summary, deleted it and disabled history. The separate Room consent and delayed-write regression also passed (two tests in 3.275 s). Early test harness errors involved scrolling a fixed Back button and replacing an active Compose root. The corrected test clicks Back directly and disposes the prior composition before installing the replay content.

The real foreground service test with history disabled passed in 9.818 s. It used the same search and preview, preserved the trip owner across activity recreation, stopped via the UI and verified no saved summary. Neither test simulates Android system GPS or proves real-world arrival. Pack selection through the Android file picker remains outside this test.

With airplane mode on and Wi-Fi off, the controlled arrival ran again in 18.798 s and both post-restart and Room tests passed in 3.208 s. Airplane mode was restored to off. The standard debug, instrumentation and unsigned release builds, 34 coordinator offline checks, host audits, 357 Gradle XML executions (258 distinct cases), eight lint reports and debug and release APK baseline checks passed again. SQLite and Skiko emitted JVM native-access warnings.

The additional stationary continuity check requires at least 25 distinct fresh callback timestamps spanning at least 30 seconds with no observed gap above three seconds within 150 seconds. This is a diagnostic threshold chosen for the nominal one-second request. The watermark includes weak observations, so passing would establish delivery only. The first attempt received no timestamps. During the second, Android reported 23 app deliveries and the coordinator observed 23 timestamps. Both timed out. GNSS reports stopped increasing during the second attempt. The cause remains undetermined.

The third 150 s check after restoring connectivity also timed out with zero new timestamps. Between roughly 42 s and 118 s, Android satellite status messages increased from 79,179 to 81,447 while messages for satellites used in a fix stayed at 10,284. Location reports remained at 663 for the full run. The provider stopped after cleanup. Retest the sustained command stationary under unobstructed sky. If repeated open-sky tests fail, compare against a second handset before attributing the issue to the app or receiver.

On the fourth attempt, Android GNSS reports rose from 663 to 685 and the isolated app's delivery count rose from 23 to 45. The coordinator observed 22 distinct timestamps. All three counts agree, but the 150 s check failed to reach 25 observations spanning 30 s. No location report was added during the first 49 s of provider activity.

The fifth attempt passed the unchanged stationary continuity check on the V2153 in 45.389 s including setup and teardown. Android GNSS reports rose from 685 to 716 and app deliveries from 45 to 76. The test observed at least 25 distinct timestamps spanning at least 30 s with no observed gap above three seconds, then verified manual stop and no saved history. The provider stopped after cleanup. This is one passing run after four failures. Repeatability, position accuracy and moving vehicle guidance remain unverified.

## Phase 4 offline routing and road matching

TripCoordinatorTest.rejoiningViaDifferentApproachCannotResumeProhibitedTurn reproduced a forbidden turn after rejoining a route. The initial C → A route was legal from a standing start. After two D → C projections and three fixes at C, the old coordinator returned GUIDING on C → A despite the D → C → A prohibition. The updated coordinator withholds the cue, requests a new route with the incoming edge and receives C → B → A. LocalCarRouter also checks the incoming edge against car-accessible directed edges and rejects worker replies that violate the first turn. Plain previews have no observed approach.

SignedIndiaPackTest.parallelRoadsPreferOneMetreOverTenAndWithholdAmbiguousCues uses a controlled graph with the farther road listed first. A missing course suppressed initial guidance. Three eastbound fixes selected the road 1 m away over the one 10 m away. At equal distance both instruction and remaining distance disappeared. These tests exercise synthetic restrictions and geometry. The bounded Delhi snapshot lacks turn restriction relations, so it cannot verify real Delhi turn legality. When no directed approach was observed, the app cannot establish incoming turn restrictions from a junction fix alone.

### Bremen routing workload and results

The [benchmark instructions](../../tools/pack-builder/README.md#phase-4-offline-urban-routing-benchmark) identify the source PBF, checksum, generator, commands and timing scope. Data © OpenStreetMap contributors via Geofabrik, ODbL 1.0. Two generations from the same input produced byte-identical TSV files, SHA-256 `62dd1dfc9b12331b2ba0441f111379591f08fdf9c9066fbc3b34c7fefdba2daf`. The TSV was present only in the instrumentation APK. The Android application and release APKs contained no workload.

The test graph contained 69,202 nodes, 72,610 source segments and 125,615 directed car edges. Of 1,201 source restriction relations, 677 survived profile and completeness checks, producing 788 banned movements. The other 524 were excluded by conservatively closing affected junctions or ways, including unsupported via-way cases. This deliberately reduces connectivity. The production Delhi importer still rejects unsupported relations.

The independent movement check agreed with the compiler. On Android, direct worker replies were checked with and without incoming edges. At 20 junctions with four outgoing choices, 30 restrictions included 27 prohibitions and three mandatory movements. All 27 prohibited direct routes produced legal alternatives in the retained graph. Separately, a host test used coordinates from Bremen ways 4005919 and 4319818. A simulated position between the divided carriageways remained ambiguous at rest and at low speed. Opposite motion selected the respective one-way roads and the isolated segments rejected reverse traversal.

The V2153 ran Android 14 (API 34) with the debug app. Airplane mode was on and Wi-Fi off before and after the 106.166 s instrumentation run. The workload and both Delhi map and wrong-turn replays passed. Airplane mode was restored to off. The combined run measured the following times for in-memory calculation and route validation.

| Operation | Distinct starts | Reference distance | Median | p95 | Maximum |
| --- | ---: | ---: | ---: | ---: | ---: |
| Route | 50 | 20.005–20.994 km | 898.48 ms | 1,130.27 ms | 1,360.18 ms |
| Reroute with incoming edge | 50 | 20.017–20.992 km | 911.52 ms | 1,097.45 ms | 1,109.78 ms |

All 100 distances matched the integer reference within 0.1 mm. Both groups passed the [TRD](../TRD.md) 2 s p95 target on this handset. The reference uses the same graph distances, so this checks path selection, not geographic accuracy. This run does not establish complete OSM coverage, traffic legality in Delhi, cold-start or UI latency, other device tiers or vehicle performance.

The final host reports contained 355 executions across 256 distinct class and method pairs with zero failures, errors or skips. The overlapping network-denied suite passed 32 tests. The signed Delhi check returned 41 edges and 1,179.615 m. Debug, instrumentation and unsigned release builds and both baseline checks passed. Eight lint reports had no findings. Gradle reused unchanged outputs. Desktop SQLite produced a JVM native-access warning. Six compiler checks and five pack-builder tests passed. System Ruff 0.15.22 flagged nine existing import placements. CI-pinned Ruff 0.17.8 passed the repository without source changes to those files.

## Phase 3 sensor capture and fusion

The foreground trip service now forwards IMU registration failure and unreliable accuracy callbacks to TripMotion. Accuracy callbacks have no sensor timestamp, so the cutoff uses elapsed realtime at callback receipt. The estimator discards buffered pairs through that cutoff. A delayed orientation reading cannot undo an orientation loss. Restoring stream cadence alone does not establish a stable mount.

Two host regressions in TripEstimatorOwnerTest cover buffered pairs after interruption and delayed rotation after accuracy loss. The separate opt-in stationary device check runs the production capture adapter, ordering and pairing code and estimator with the activity visible. Install matching debug and instrumentation APKs, unlock the device and run

```sh
adb -d shell am instrument -w -e liveImu true -e class org.aeronavis.app.MotionCaptureDeviceTest org.aeronavis.app.test/androidx.test.runner.AndroidJUnitRunner
```

After a two-second warmup the check measures five seconds of consumed pairs. It requires 50–250 Hz, a pair at most 150 ms old, no timeline drops and no mount or maneuver authorization. This range checks runtime eligibility only. It does not qualify 100 Hz training data. The check excludes GPS and vehicle alignment.

On the V2153 (Android 14), the five-second interval yielded 497 consumed pairs at 99.39 Hz, zero detected gaps and zero drops. The stationary check passed without granting maneuver authorization. The five selected history, foreground service and map tests also passed on the updated APK, including controlled rerouting and arrival. This run did not exercise moving alignment or GNSS loss during a drive.

Gradle assembled debug, instrumentation and unsigned release APKs. The host XML reports contained 341 executions across 248 distinct class and method pairs with zero failures, errors or skips. These totals include repeated variants and reused outputs. Both APK baseline checks passed and eight lint reports contained no findings.

### Extended Phase 3 checks

Keep the test phone stationary and unlocked. For the extended check, run

```sh
adb -d shell am instrument -w -e stationaryImu true -e class org.aeronavis.app.MotionCaptureDeviceTest#sustainedStationaryCalibration org.aeronavis.app.test/androidx.test.runner.AndroidJUnitRunner
```

The first extended V2153 run delivered 5,967 pairs in twelve consecutive five-second intervals after warmup. Each interval had 497 or 498 pairs, zero detected gaps and zero drops. The parked calibration reached READY without resolving vehicle yaw or authorizing a maneuver. These counts describe the stationary device session only.

The final debug build repeated the extended check with the Android thermal adapter and health monitor sampled once per second. All 60 checks passed. Across twelve timed intervals the estimator consumed 5,988 pairs with window rates of 99.22–99.64 Hz, no detected gaps and no drops. The measured intervals include small scheduling delays. The instrumented test took 64.756 s including setup, warmup and cleanup. This measures the stationary capture path, without GNSS or route processing in the same run.

The final device regression run passed six additional tests in 27.297 s. The short stationary check measured 499 pairs at 99.48 Hz with zero gaps and drops. History, notification stop, map rendering and controlled route replay passed.

The final Gradle run assembled debug, instrumentation and unsigned release APKs. The host reports contained 351 executions across 252 distinct class and method pairs, with zero failures, errors or skips. Counts include reused outputs and overlapping suites. Eight lint reports had no findings. Both APK baseline checks passed. The desktop SQLite driver emitted a JVM native-access warning.

Two new TripEstimatorOwnerTest cases initially failed. A mount change could expose a propagated position as satellite-only, and the watchdog missed an IMU stall if GNSS was already in OUTAGE. The publication check now withholds a propagated position after loss of alignment until the next accepted fix. The watchdog checks propagation age even after the outage transition. A delayed GNSS callback during valid alignment retains the prior estimate without maneuver authorization.

The constant-speed reference uses 400 steps of 10 ms each, due north at 5 m/s. It checks every point against the analytical trajectory, reaching 20 m north. The reference radius for isotropic 2 m standard deviation is 2 × √(−2 ln 0.05) m. The predicted bound grows during the outage. This verifies the calculation under specified assumptions. Field coverage of the confidence region remains unmeasured.

The independent turn and braking reference starts north at 5 m/s, follows a 10 m radius left arc for two seconds, then brakes at 2 m/s² for one second along the tangent. The test passed the 0.05 m horizontal component tolerances and 0.02 m/s speed tolerance. The tolerances apply to ideal inputs only.

The controlled TripCoordinatorTest journey imports the pilot pack and supplies 100 Hz inertial measurements at the production TripMotion boundary. It verifies parked calibration, forward acceleration, independent alignment confirmations, fused guidance, four seconds without GNSS, a last-known marker with the instruction removed, rejection of duplicate recovery evidence, and arrival on the third independent destination fix. The three-second freshness deadline leaves one second counted as outage at the four-second check. This is a synthetic route and motion trace. Real mounted-car drift, yaw accuracy, tunnel performance and recovery latency require the deferred field trials.

## Phase 2 Android device follow-up

On a V2153 running Android 14 (API 34), the Delhi debug build and its instrumentation APK installed successfully. HistoryDeviceTest, historyIsReachableFromBrowse, recreateThenStopUsingPublishedNotification and signedDelhiRoadsAndRouteAreRendered each passed twice. The first renderer run used airplane mode with Wi-Fi off. The repeat renderer run had no confirmed offline status. The renderer test queried visible road, route and destination features through MapLibre.

The Android document picker imported the signed Delhi ZIP (SHA-256 `de2b9b46fa51b9cf9e2300634cdaddff31960c99bf33795a9b677404ff17787e`). After restarting the app, Check local pack reopened it without reimport. On both previews, Purana Quila Road (28.617189, 77.240123) to Sher Shah Road (28.6092706, 77.2397821) returned 2,430 m and about five minutes. The restart run confirmed airplane mode on and Wi-Fi off at both ends. These are manually selected public map points. The estimate was not measured in traffic. This endpoint pair differs from the JVM check below.

On the same offline phone, `offlineJourneyTracksReroutesAndArrives` passed in 14.204 s. The controller received controlled positions on the signed Delhi graph. MapLibre followed the start, junction and detour with a visible position marker. The first wrong-turn observation suppressed the instruction. Two more produced a new route through the junction. Arrival stayed pending until three destination observations. This exercises the app controller, local router and driving UI independently of Android location acquisition.

A combined run passed all five selected device tests in 19.595 s including the two map tests, history database, history entry and notification stop after recreation. The first separate GPS check timed out after 60 s. The retry checks service readiness separately, requires the same active trip throughout and waits up to 120 s for a GPS callback. Android reported the GPS provider started and registered for AeroNavis. Both 120 s retries timed out with the same trip active. Across the last retry, Android aggregate satellite status messages increased from 58,816 to 62,209. The used-in-fix count stayed at 10,063 and location reports stayed at 635. The provider stopped after cleanup. No coordinates were logged. No fresh system fix was observed during these attempts.

Two subsequent stationary runs of `TripServiceDeviceTest#foregroundServiceReceivesLiveGps` passed on the V2153. The first took 6.133 s with airplane mode off at the post-check. The second took 7.599 s with airplane mode on and Wi-Fi off before and after instrumentation. Airplane mode was restored to off. These durations include test setup and cleanup. They do not measure time to first fix. The foreground service received a GPS callback for the active trip without requiring network access. The device had recently received a fix, so this check does not establish offline cold-start behavior.

Live GPS matching on Delhi streets, voice timing and physical accuracy remain unverified. The emulator-only mock GPS test was excluded.

## Phase 2 offline Delhi lab · 31 December 2026

The [pack builder and device instructions](../../tools/pack-builder/README.md#extended-delhi-build-and-android-check) identify the bounded snapshot, build profile and endpoint pair. Source data © OpenStreetMap contributors, ODbL 1.0. Local testing used a fresh ephemeral key. No production authority or distribution approval was supplied.

| Verification | Evidence |
| --- | --- |
| Offline pipeline | With macOS network denial applied to the JVM, the app reader verified the ZIP, installed and reopened it, searched the listing index, read a zoom 16 road tile by XYZ coordinates, and routed from Purana Quila Road to Justice Sunanda Bhandare Marg / Sher Shah Road. 41 edges summed to 1,179.615 m. The three-minute estimate uses class assumptions. Neither value was compared with a measured trip. |
| Map data | 876 vertices, 932 segments, 37 road-linked listings and 33 PBF tiles. Zoom 16 decoded 371 building features and 99 place features across tile boundaries. Counts include clipped geometry. There were no turn restrictions supplied in this extract. Controlled fixtures tested prohibitions, mandatory turns, invalid via ways, one-way reversal and access exclusions. |
| Android | Debug, instrumentation and unsigned release APKs assembled. Debug signing verified. APK checks passed. DEX inspection found the lab key and catalog only in debug. The standalone ZIP matched the instrumentation asset byte for byte. No ZIP was embedded in either user APK. |
| Regression | 335 host executions (246 distinct class and method pairs), zero skips or failures, six additional desktop checks, eight lint XML reports without findings. The network-denied suite reran 28 overlapping tests. Gradle reused unchanged outputs. Desktop SQLite, Skiko and APK signing emitted JVM native access warnings. |
| Python | Ruff, 179 pytest tests with 57 subtests and six isolated compiler tests passed. The release checker now verifies both glyph ranges and license files against the inventory. Missing notice and altered font regressions passed. |
| Remaining | At the time of the initial build no device was attached. See the Android device follow-up above for subsequent results. Gestures, GPS preview, actual driving, turn timing and battery remain unverified. Existing controlled reroute and arrival tests passed. No real-world accuracy or release approval follows from this run. |

The host build used the Android tasks in the previous section below with the following additional options. The network-denial task is macOS-only.

```sh
-PosmLabDirectory="$LAB/output" -PosmStart=9006449827 -PosmEnd=6345186416 \
  :trip-coordinator-tests:verifyOsmLab :trip-coordinator-tests:offlineTest
```

## 30 December 2026 · Quality recheck on 4c31c7a plus local edits · HOLD

The macOS SDK 36 build assembled debug, instrumentation and unsigned release APKs. Across Android module host results, 334 executions passed (245 distinct class and method pairs, zero errors, failures or skips). Six additional desktop UI and privacy tests passed. Eight lint XML reports contained no issues. Both baseline APK policy checks passed. Gradle reused unchanged task outputs. The bundled desktop SQLite and Skiko libraries emitted native access warnings. The initial duplicate JVM facade from sharing the speech code was resolved before this run.

| Area | Evidence and remaining limits |
| --- | --- |
| Map provisioning | The publication check stopped on the missing publisher public key as designed. A separate host test used a temporary RSA key and test-only ZIP catalog, exercised installation and offline reopening, and rejected a missing second region. No official pack was approved. |
| Tile integrity | The test archive carries an encoded renderer fixture. The SQLite regression rejects a bad second row, duplicate coordinates, malformed lengths and null data. The loader checks every vector layer envelope. Geographic coverage, feature geometry and full-pack load time remain unverified. |
| Directed departures | The signed sample journey started halfway along a 42 m edge with approximately 21 m remaining. Missing and reverse courses withheld the route. A separate synthetic 445 m leg exercised a live start outside the junction radius, rejected a shortcut behind the driver and paused when the reported course reversed. The router checks the requested first hop and banned turns again when accepting worker results. |
| Routing and UI | The bounding-box index test compares square queries against exhaustive results, including directed crossing roads with distant endpoints. Drawing queries a local window. City-scale memory and frame time are unmeasured. The debug route button and instrumentation selector share a resource. |
| Motion and guidance | Ordered synthetic IMU tests exercise integrated horizontal acceleration, spike rejection, delayed observations and revocation. The coordinator rejects older callbacks following a malformed position. The GNSS outage horizon remains zero. |
| History | Room host tests exercise migration and consent withdrawal. Invalid distance and duration combinations now fail before insertion. The real-device reopen and withdrawal test compiled. ADB listed no device. |
| Voice and backend | The mock transport checks all three gateway paths. Release uses optional offline system TTS. No physical playback or live Sarvam request was verified. Separate rate limiters no longer share a default client bucket. |
| ML | The gate rejects invalid seeds, unrepresentable measurements and dynamic artifact shapes. No production model was trained or shipped. |
| Python | Ruff and 178 tests with 57 subtests passed. The separate HTTPS interruption and recovery scenario passed. |

On macOS the coordinator network-denial task reran 27 overlapping tests, including signed pack installation and restart. The explicit publication task failed with `Missing indiaPublisherSpki public key`. There is no verified release catalog here. Supply the approved public key and production pack directory as documented by the publisher. Keep private keys outside the repository.

The Android workflow now offers a manual API 35 emulator step for Room reopen and withdrawal, the history screen and notification stop after recreation. The workflow YAML parsed and the shell step passed `bash -n`. It has not run on a runner. The separate synthetic location test needs a prepared emulator. ADB found no device, and mounted field validation remains deferred. No road accuracy, battery or latency claim follows from these results.

From the repository root with the SDK and cached dependencies configured, reproduce the host run with the following commands. The explicit publication check requires the inputs in the [pack builder guide](../../tools/pack-builder/README.md#verify-distribution-before-publication).

```sh
python -m ruff check .
python -m pytest -q -ra
python -u tools/pack-delivery/verify.py -v
# macOS only, requires sandbox-exec
(cd android && ./gradlew --offline :trip-coordinator-tests:offlineTest)
(cd android && ./gradlew --offline --no-daemon -Pkotlin.compiler.execution.strategy=in-process --max-workers=2 --continue -PverifyPilotReader=true -I ../docs/validation/device-audit/audit.gradle :device-audit:test --tests DeviceAudit --tests PrivacyAudit :trip-coordinator-tests:test :app:assembleDebug :app:assembleDebugAndroidTest :app:assembleRelease test :app:lintRelease lintDebug :core:maps:renderer:assembleDebug)
```

## Earlier release navigation and mounted alignment on 4c31c7a plus local edits · HOLD

The earlier macOS SDK 36 build matched 290 Android inputs in the working tree, excluding unrelated untracked bin directories and the generated history schema. The commands below produced debug, instrumentation and unsigned release APKs. Gradle reported 320 host test executions across 236 distinct class and method pairs with zero errors, failures or skips. Eight lint XML reports contained no issues. The desktop SQLite driver emitted a JVM warning about future native access restrictions. Initial D8 compilation failed on a labelled return inside Compose and the test fixture setup had reversed directory arguments. Both were corrected before the passing rerun.

- `SignedIndiaPackTest` uses a test-signed Python ZIP, validates one-way preview and a real controller session with controlled fixes through arrival, rejects a mismatched archive digest and out-of-bounds junction, and checks recovery and tamper rejection. `IndiaRegionIntegrationTest` checks RSA separately, a denied parallel edge, a legal reverse journey and a turn detour.
- `TripEstimatorOwnerTest.mountedPairsRequireIndependentForwardFixesThenRevokeOnTilt` exercises ordered 100 Hz pairs, parked calibration, three matching accelerations, northward velocity, fused updates and revocation. This is synthetic input. Missing rotation, delayed GNSS and limited bearing accuracy can prevent qualification. The approved outage window remains zero seconds.
- Ruff, 175 Python tests, 57 subtests and the loopback HTTPS transfer test passed. Both APK baseline checks passed. Run the following from `android/` with `ANDROID_HOME` configured after assembly.

```sh
python app/release/check_baseline.py app/build/outputs/apk/debug/*.apk
python app/release/check_baseline.py --release app/build/outputs/apk/release/*.apk
```

See [publication blockers](../release/PUBLICATION_BLOCKERS.md) for publisher inputs, device verification and field requirements. The instrumentation APK was assembled only.

## Earlier phase 1 signed region integration on 4c31c7a plus local edits · HOLD

The nine-asset synthetic pilot ZIP was rejected by the India reader at the glyph path. The builder now produces a separate [India catalog profile](../../tools/pack-builder/README.md#india-catalog-archives). Existing synthetic pilot archives remain ineligible for India routing.

A temporary SDK 36 build on macOS matched 181 Android and audit source inputs. The first release integration run failed because an unsigned graph was expected to be ready. Its route checks remain in the graph inspection test and the controller now rejects unsigned input. The Android host runner could not load the device SQLite library, so the cross-language test runs in the JVM coordinator module with the bundled desktop driver.

- Gradle completed 317 test executions (235 distinct class and method pairs), zero failures, errors or skips. Eight lint reports were clean. Debug, test and unsigned release APKs assembled. Both baseline APK checks passed.
- SignedIndiaPackTest built the archive via Python, imported it locally, checked the route, simulated a directory rename interruption, reopened offline and rejected changed sequence, missing trust, corrupt replacement and modified graph. The ZIP used a test-only signer. A separate test exercised RSA verification with a temporary key pair.
- Python passed 175 tests and 57 subtests. Ruff passed. The separate loopback HTTPS transfer and recovery scenario passed on the synthetic pilot format.

Run from the repository root with Python 3.12 and SDK 36 configured.

```sh
python -m ruff check .
python -m pytest -q -ra
(cd android && ./gradlew --offline --no-daemon -Pkotlin.compiler.execution.strategy=in-process --max-workers=2 --continue -PverifyPilotReader=true :app:assembleDebug :app:assembleDebugAndroidTest :app:assembleRelease test :app:lintRelease lintDebug :core:maps:renderer:assembleDebug)
python -u tools/pack-delivery/verify.py -v
```

Cached Gradle dependencies are required for offline runs. No signed release, on-device document picker, real map rendering, live guidance, publisher approval or physical validation is implied by the host results.

## Cross-module regression pass on 9976d9e with local edits · HOLD

The macOS build used an isolated SDK 36 workspace. All 174 Android and host audit inputs compared byte for byte with the working tree. Physical trials were excluded by request.

| Boundary | Reproduction and correction | Evidence |
|---|---|---|
| GNSS to guidance | The estimator retained GOOD during a weak fix. TripCoordinator now tracks callback order separately from accepted position time. TripEstimatorOwner degrades quality without advancing the trusted fix or retaining a prediction anchor. | TripCoordinatorTest reproduced the GOOD mismatch and checks delayed callbacks, duplicates and timeout. |
| Android recorder to Python | Expired consent, incomplete exports, duplicate drives, reordered samples and incorrect frame metadata could cross the archive boundary. ResearchTripRecorder validates sessions, checks digests and stages exports before publication. Malformed encrypted manifest content previously raised JsonSyntaxException. Invalid metadata now refuses export. | ResearchRecorderTest includes an encrypted synthetic round trip through the Python pilot CLI. Archive reader tests check consent expiry, units and frames. The recorder still buffers streams in memory and is separate from production trip capture. |
| Voice client to proxy | A valid WAV with extra chunks could fail the Android decoder. The proxy rewraps validated PCM in a standard header. The Saaras client bounds replies and call duration and disables redirects and automatic retries. VoiceQuery checks connectivity again after permission and capture. | Proxy WAV fixture with extra metadata and Android multipart interceptor tests. No live provider or microphone run. |
| CI coverage | The Android workflow now runs all module test tasks, release lint, the Python pilot reader and loopback pack recovery. | Local runs only. Hosted CI remains unverified. |

Final Gradle XML contained **296 executions across 221 distinct class and method pairs**, zero failures, errors or skips. Eight lint reports were clean. Debug, instrumentation and unsigned release APKs assembled. Baseline checks passed. Release SHA-256 was `a5cef4117de0917ca6c8a5727c135e010bc6fd38661eab7c8fcf9a5cd2cf884d`. Native stripping warnings for MapLibre, SQLite and AndroidX graphics and JVM native access warnings for Skiko and SQLite remain.

Separate host runs passed the release journey (24), UI audit (19), region manager (7), search (9), preview (9), driving (4) and coordinator (22). These overlap with standard tests. One HTTPS loopback scenario verified interruption, recovery, corrupt update handling and offline reopening with synthetic packs. Python passed 169 tests and 57 subtests. Ruff, pip dependency consistency, 13 YAML parses and Git whitespace checks passed. After the final malformed manifest fix the Android builds, standard tests, lint and APK checks ran again incrementally.

```sh
python -m pytest -q -ra
python -m pip check
ruff check .
git diff --check
cd android
./gradlew --max-workers=2 --offline --continue --no-daemon -PverifyPilotReader=true clean :app:assembleDebug :app:assembleDebugAndroidTest :app:assembleRelease test :app:lintRelease lintDebug :core:maps:renderer:assembleDebug
./gradlew --max-workers=2 --offline --continue -PverifyPilotReader=true -I app/release/release.gradle -I ../docs/validation/device-audit/audit.gradle :trip-coordinator-tests:releaseJourney :device-audit:audit :feature:region-manager:offlineTest :core:maps:search:offlineTest :feature:preview:offlineTest :feature:driving:offlineTest :trip-coordinator-tests:offlineTest :core:storage:regions:test :core:storage:transfer:test :feature:diagnostics:test :feature:voice-search:test :feature:summary:test :app:assembleDebug :app:assembleDebugAndroidTest :app:assembleRelease testDebugUnitTest :core:storage:history:test :app:lintDebug :core:maps:renderer:assembleDebug :core:maps:renderer:testDebugUnitTest :core:maps:renderer:lintDebug :device-audit:test --tests DeviceAudit --tests PrivacyAudit
python3 app/release/check_baseline.py app/build/outputs/apk/debug/*.apk
python3 app/release/check_baseline.py --release app/build/outputs/apk/release/*.apk
cd ..
python -u tools/pack-delivery/verify.py -v
```

Offline Gradle runs require a populated dependency cache. No emulator or device tests ran. The release variant still lacks an approved region and production navigation entry point. The APK is unsigned and excludes model deployment. See [publication prerequisites](../release/PUBLICATION_BLOCKERS.md).

## Release checks on 9976d9e plus local changes · HOLD

No production route is available in the release variant. See [publication prerequisites](../release/PUBLICATION_BLOCKERS.md). This pass used an isolated Android SDK 36 build on macOS. Compared 174 Android and audit input files with the workspace byte for byte.

| Regression | Result |
|---|---|
| An otherwise legal worker route substituted a U-turn for the pinned instruction. | The new coordinator test failed before the fix. The coordinator copies worker collections and LocalCarRouter checks the maneuver generated by the graph. A mismatch pauses guidance before display and translation. The pilot still has node-based instructions. |
| One spurious fix on the final leg caused irreversible arrival. | The test reproduced ARRIVED instead of PAUSED. Three consecutive destination matches and a fresh authorized fix are now required. During confirmation the previous cue and distance disappear. This reuses the provisional recovery threshold and cannot rule out correlated GNSS errors. |
| History consent had a separate label and switch. | The new host interaction failed before the change. At 160% font size the label, retention caption and state now belong to one toggle. All 216 control observations were visible with one callback each. All 12 notice layouts reached the end. Physical TalkBack remains open. |
| Release unit tests were absent from the initial task graph. | Enabled the release host test builder. The standard coordinator test now checks the zero-second qualification table. Added release lint and compiled APK checks to CI. |

From android with ANDROID_HOME set, using cached dependencies, built and tested with

```sh
./gradlew --max-workers=2 --offline --continue --no-daemon clean :app:assembleDebug :app:assembleDebugAndroidTest :app:assembleRelease :app:testReleaseUnitTest :app:lintRelease testDebugUnitTest :core:storage:history:test :feature:summary:test :trip-coordinator-tests:test :app:lintDebug :core:maps:renderer:assembleDebug :core:maps:renderer:lintDebug
./gradlew --max-workers=2 --offline --continue --no-daemon -I ../docs/validation/device-audit/audit.gradle :device-audit:test --tests DeviceAudit --tests PrivacyAudit :device-audit:audit
./gradlew --max-workers=2 --offline --continue -I app/release/release.gradle -I ../docs/validation/device-audit/audit.gradle :trip-coordinator-tests:releaseJourney :device-audit:audit :feature:region-manager:offlineTest :core:maps:search:offlineTest :feature:preview:offlineTest :feature:driving:offlineTest :trip-coordinator-tests:offlineTest :core:storage:regions:test :core:storage:transfer:test :feature:diagnostics:test :feature:voice-search:test :feature:summary:test :app:assembleDebug :app:assembleDebugAndroidTest :app:assembleRelease testDebugUnitTest :core:storage:history:test :app:lintDebug :core:maps:renderer:assembleDebug :core:maps:renderer:testDebugUnitTest :core:maps:renderer:lintDebug
python3 app/release/check_baseline.py app/build/outputs/apk/debug/*.apk
python3 app/release/check_baseline.py --release app/build/outputs/apk/release/*.apk
"$ANDROID_HOME/build-tools/36.0.0/apksigner" verify app/build/outputs/apk/release/*.apk
```

The three Gradle runs passed. The combined Android XML reports contain 250 executions, including 31 release app tests, with 183 distinct class/method pairs and zero failures, errors or skips. Separate overlapping offline suites passed for journey (23), privacy and accessibility (19), coordinator (21), region manager (7), search (9), preview (9) and driving (4). App debug and release lint and renderer debug lint found no issues. Debug, instrumentation and unsigned release APKs assembled. Both content checks passed. JVM native access warnings remain. The new Linux CI workflow has only been exercised locally on macOS.

The unsigned release APK SHA-256 was `cfba3f049c34b1a9c0faecf86e0ee4d4f6028a3265caad85b610bfd15173d56e`. Signature verification exited 1, as expected for the unsigned build. ADB reported zero connected devices. Instrumentation, physical drives, battery, backup/restore and production voice or ML were not verified.

At repository root, `python -m pytest -q -ra` passed 166 tests and 54 subtests. Ruff and git diff --check passed. The field auditor exited 1 with HOLD and zero accepted drives. No raw recordings, operator attestations or release signatures were generated.

## Parked calibration integration · local changes on 0b6a5e8

The debug pilot now connects explicit confirmation to the existing rest estimator through TripMotion. [Operation and assumptions](../../android/TRIP_SERVICE.md#optional-parked-gyro-check). Previously no trip path collected a rest window.

- TripEstimatorOwnerTest feeds controlled 100 Hz sensor pairs through the timeline and periodic health checks. A 0.01 rad/s gyro offset reaches the diagnostic prediction. Guidance stays satellite-only with zero car constraints. Invalid accuracy clears the correction. Additional cases cover ordinary startup, stale confirmation, speed, stall and callbacks after stop.
- TripCoordinatorTest.parkedStartCancelsCalibrationOnMotionButKeepsRouting uses the local pilot archive, preview, controller and coordinator. A 2 m/s speed report cancels the check. The C → A route still reaches guidance. This fixture uses synthetic geometry.
- Repeated both Gradle commands below with SDK 36. The offline run covered 619 tasks, the ordinary run 591 including incremental tasks. XML results show 216 executions and 180 distinct class/method pairs, no failures, errors or skips. Overlapping host suites passed for release journey (21), privacy (18), region manager (7), search (9), preview (9), driving (4) and coordinator (19). The 46 focused JVM tests also passed. All 173 compared build inputs matched. Debug, instrumentation and unsigned release APKs assembled. Both APK baseline checks passed. App and renderer debug lint found no issues. Root pytest passed 160 tests and 47 subtests. Ruff and git diff --check passed. JVM native access and Unsafe warnings remain.
- Device UI interaction, real capture timing, moving alignment, outage accuracy and production packs remain unverified. No instrumentation or field run was executed in this pass.

## Car estimator follow-up on 0b6a5e8 · local edits

The two Gradle commands recorded below passed with SDK 36. The final offline run covered 619 tasks and the ordinary build 591, including incremental tasks. XML reports contain 211 executions (48 in the coordinator harness), 177 distinct class and method pairs, zero failed, skipped or errored. The seven host suites below passed with unchanged counts. The 44 focused JVM checks overlap those results. Debug, instrumentation and unsigned release APKs assembled. Both baseline APK checks passed. App and renderer debug lint were clean. All 173 compared Android and audit source, test and configuration files matched the build copy. Root pytest passed 160 tests and 47 subtests. Ruff, pip check and git diff --check passed. The test environment lacked the Ruff module, so the installed ruff executable was used. JVM native-access and deprecated Unsafe warnings remain.

| Controlled regression | Observed before correction | Verified behavior |
|---|---|---|
| TripEstimatorOwnerTest, level northbound at 5 m/s, 50 × 10 ms | Identity attitude made north lateral and reduced speed to about 0.000019 m/s. | Moving course seeds ENU yaw. Northbound speed stays at 5 m/s. Missing course or low speed keeps the aligned fixture out of fused mode until fresh moving course. |
| CarMotionConstraintTest, lateral velocity and 2 m lever arm | Velocity-only Jacobian produced 0.11111 m/s. Invalid frames could enter correction. | [Analytical check](../../android/core/fusion/covariance/COVARIANCE_DESIGN.md) gives 0.68008 m/s. Tests check attitude, bias, posterior variance, reflected and zero frames and short rate vectors. |
| RestAlignmentEstimatorTest, five seconds at 1 rad/s | Constant turning passed the variance check as parked bias. | Reject a mean rate magnitude over 0.05 rad/s. This provisional ceiling follows the straight-motion threshold and still requires parked confirmation. |
| TripEstimatorOwnerTest, sensor stall or rejected GNSS spike | A healthy fused reason survived the transition. | Health labels derive from the valid current mode and good fix quality. Rejected fixes suppress them. |

These are software fixtures. No device instrumentation, field runs, production map pack or live provider calls were executed in this pass. Live guidance remains satellite-only. Release remains on hold.

## Navigation and history follow-up on 0b6a5e8

This section records the preceding local run. The fixes address pilot behavior. Release remains on hold.

| Failure reproduced | Correction and regression evidence |
|---|---|
| A single jump D → A skipped C and reported arrival. Returning to the start of C → A retained the halfway distance. | TripCoordinator waits for three consistent matched fixes after a skipped junction or significant reverse progress. It clears the cue and recomputes the leg fraction. See aSingleJumpAcrossAnUnseenLegCannotDeclareArrival and returnToStartOfLegCannotKeepStaleHalfwayDistance. |
| The worker could replace a 2 m synthetic leg with 500 m and still start guidance. | LocalCarRouter.accepts checks directed edges, access, forbidden turns, individual costs, total and identity against the pinned graph. See routeMustMatchPinnedEdgeCosts and workerRouteMustRespectGraphAndRestrictions. |
| An unknown heading could decide a fork. A NaN segment fraction could win. | RoadHypothesisScorer compares headings only with complete course evidence and screens projected fractions. See RoadHypothesisScorerTest. |
| Silent sensors left GOOD visible. The first delayed IMU callback could publish an expired satellite pose. | TripEstimatorOwner.tick expires quality without callbacks. publish withholds stale satellite coordinates. See silentSensorsCannotLeaveQualityGood and staleSatellitePoseCannotBePublishedAsValidByALaterImuPair. |
| One interruption inflated gap counts, and pre-failure samples could restore cadence. | TripMotion clears cadence, counts one gap until fresh pairing, and discards buffered readings through the failed observation. See interruptionCountsOnceAndAnUnreliableBurstCannotRestoreCadence. |
| Stop cleared the arrival flag and planned distance before service cleanup. Invalid metrics entered history. Reads could mask a committed write. | TripCoordinator freezes totals before detaching. TripHistoryRepository checks finite values and expiry arithmetic. SummaryController.finish saves without loading unrelated history. History retry reloads only. See stopCleanupPreservesArrivalAndPlannedDistance, invalidMetricsCannotEnterHistory and SummaryControllerTest. |

The initial combined run found that the privacy fixture lacked the newly required graph validator. It now uses the same LocalCarRouter check. Repeated the Android command in the next section, then ran the following from the isolated android directory with SDK 36 and the cached dependencies.

```sh
./gradlew --max-workers=2 --offline --continue --no-daemon :app:assembleDebug :app:assembleDebugAndroidTest :app:assembleRelease testDebugUnitTest :core:storage:history:test :feature:summary:test :trip-coordinator-tests:test :app:lintDebug :core:maps:renderer:assembleDebug :core:maps:renderer:lintDebug
python3 app/release/check_baseline.py app/build/outputs/apk/{debug,release}/*.apk
```

Both Gradle invocations passed. The XML reports contain 204 executions including 46 in the coordinator harness, 172 distinct class and method pairs, no failures, errors or skips. Separate overlapping host runs passed for release journey (20), privacy/device audit (18), region management (7), search (9), preview (9), driving (4) and offline coordinator (18). The audit runs on the host. The APKs assembled, both baseline checks passed and app and renderer debug lint reported no issues. Compared 173 source, configuration and test files against the build copy byte for byte. Root Python tests passed (160 plus 47 subtests), as did Ruff, pip check and git diff --check. Host SQLite native access warnings remain.

No field recording, surveyed pack, live voice provider, new instrumentation execution or Android ML deployment was validated here. Three observations can still share a systematic GNSS error. Pilot edge costs are synthetic. Keeping satellite-only guidance does not establish tunnel accuracy.

## Quality follow-up on 0b6a5e8 · local edits

- The previous KITTI script wrote directly into Android assets even when the zero-change reference won. The historical MAEs were 2.3264 and 1.7606 m/s. The [new research checks](../../ml/README.md) reject that outcome. A controlled three-drive OXTS fixture exercised actual TensorFlow training, conversion and LiteRT CPU inference. Two isolated exports produced the same 9,152-byte candidate. Output stayed outside Android. This does not qualify the separate synthetic checkpoint, KITTI field performance or Android inference. TensorFlow warned about missing runtime version metadata.
- An intermediate experiment incorrectly accumulated overlapping windows as independent two-second intervals. Discard its trajectory result. The corrected evaluation uses non-overlapping windows. No model was promoted.
- Nine sampling regressions failed before the fixes, including a one-second gap hidden by a 100 Hz mean. Three Kotlin alignment tests failed on the prior code. For a phone-forward vector (2, 2), the phone-to-vehicle rotation is −45 degrees. Its second row gives zero lateral acceleration. The previous sign yielded about 2.83 m/s². Rest calibration now rejects discontinuities over 100 ms, invalid vectors and mean acceleration outside ±10% of standard gravity. This coarse sanity check does not prove the vehicle is parked. The user confirmation requirement remains.
- The guidance regression reproduced acceptance of an infinite horizon. Invalid horizons cannot enable estimated guidance and blank instructions cannot enable active guidance. The application still requires verified mounting before inertial guidance can be enabled. No outage allowance was increased.
- An oversized mock voice response previously consumed all five 1 MB chunks. The proxy now rejects the fourth chunk before reading the fifth. Tests used ASGI and a mock provider.
- Local Python 3.12 run of `python -m pytest -q -ra` passed 160 tests and 47 subtests. `ruff check .`, `python -m pip check`, `git diff --check` and the ten remediation input hashes passed. GitHub Actions have not run for these edits.
- In an isolated source copy the first Gradle run failed on a stale cached path to android.jar. Restoring the temporary SDK path and using a fresh daemon resolved it. The Android tasks below passed with 150 XML tests, zero skipped and zero failed. The seven additional host suites reported 15, 15, 9, 7, 4, 9 and 13 passes with overlap. App and renderer debug lint were clean. JVM native-access warnings remain. Debug, instrumentation and unsigned release APKs assembled. No new instrumentation or physical drives were run.

```sh
cd android
./gradlew --no-daemon --offline --max-workers=2 --continue -I app/release/release.gradle -I ../docs/validation/device-audit/audit.gradle :trip-coordinator-tests:releaseJourney :device-audit:audit :feature:region-manager:offlineTest :core:maps:search:offlineTest :feature:preview:offlineTest :feature:driving:offlineTest :trip-coordinator-tests:offlineTest :core:storage:regions:test :core:storage:transfer:test :feature:diagnostics:test :feature:voice-search:test :feature:summary:test :app:assembleDebug :app:assembleDebugAndroidTest :app:assembleRelease testDebugUnitTest :core:storage:history:test :app:lintDebug :core:maps:renderer:assembleDebug :core:maps:renderer:testDebugUnitTest :core:maps:renderer:lintDebug
python3 app/release/check_baseline.py app/build/outputs/apk/{debug,release}/*.apk
```

The APK check passed on both variants. It screens model filenames and LiteRT headers in raw resources and assets. It cannot establish arbitrary binary provenance. Real map provisioning, road matching, calibrated mounted fusion, live voice, device profiling and physical qualification remain open.

## Remediation update · 29 December 2026 · local changes only

All results in this section refer to the local remediation tree, not GitHub. Earlier logs below describe the unmodified baseline. Gradle ran in a private disposable copy populated from tracked and new source files, excluding bin directories, reports and the pre-existing generated v1 Room schema. Gradle clean ran there only. Java 25, Gradle 9.1.0, Android platform 36 and build tools 36.0.0. A fresh run needs the Android SDK and a populated Gradle cache or an online dependency resolution pass. The auxiliary host runners use macOS sandbox-exec.

Final comparison found byte-for-byte agreement for 163 Android Kotlin, Java, XML and Gradle files between the workspace and the isolated copy. The 97 paths in the audit inventory match the local edits and additions after excluding generated bin output and the prior Room v1 schema. All ten remediation input checksums passed.

### Executed commands

```sh
cd android
./gradlew --configure-on-demand --continue --max-workers=2 --offline clean
./gradlew --configure-on-demand --continue --max-workers=2 --offline -I app/release/release.gradle -I ../docs/validation/device-audit/audit.gradle :trip-coordinator-tests:releaseJourney :device-audit:audit :feature:region-manager:offlineTest :core:maps:search:offlineTest :feature:preview:offlineTest :feature:driving:offlineTest :trip-coordinator-tests:offlineTest :core:storage:regions:test :core:storage:transfer:test :feature:diagnostics:test :feature:voice-search:test :core:storage:history:test :feature:summary:test testDebugUnitTest assembleDebug :app:assembleRelease :app:assembleDebugAndroidTest lint
./gradlew --configure-on-demand --continue --max-workers=2 --offline :app:assembleDebug :app:assembleDebugAndroidTest :app:lintDebug
cd ..
python -m pytest -q -ra
ruff check .
python -m pip check
python -m pip_audit --path "$VIRTUAL_ENV/lib/python3.12/site-packages" --timeout 8 --progress-spinner off
python -m ml.scripts.export.export_litert --output-dir "$TMPDIR/aeronavis-export"
python docs/validation/device-audit/check.py
python docs/validation/field/audit_field_cohort.py
shasum -a 256 -c android/app/release/remediation-inputs.sha256
git diff --check
```

- Baseline failures included missing SDK, seven Room processor errors and a missing runtime dependency on clean host tests. Later iterations caught four fixture failures after jump gating, a watermark regression and a malformed Kotlin default argument. All were corrected. One temporary platform extraction needed restoring from the verified SDK packages after a session pause.
- Final combined build passed in 2m55s with 637 actionable tasks, 588 executed and 49 up to date. All seven debug lint reports were clean. The debug-only summary return flow and opt-in emulator test were subsequently rebuilt with app lint, 285 actionable tasks, successful. Unsigned release SHA-256 `e0648b665860367eb216350ef877f663a45ba1f72d65e74a42d8f845637f5376`. Final debug SHA-256 `a6d0998f59bc8633f7910575e91c7f7041dc44dc9d4ad8b4cc715157d76e6c60`. No release signing or release device run.
- Gradle XML reports contain 146 passing tests with zero failures, errors or skips. Fusion 28, app 25, voice 18, sensors 15, navigation 12, transfer 11, regions 9, history 7, diagnostics 5, summary 5, router 4, voice search 4 and renderer 3. Separate JUnit invocations passed 15 device-audit host tests, 15 releaseJourney, 7 region manager, 9 search, 9 preview, 4 driving and 13 coordinator tests. These include overlapping suites. Do not sum them as unique tests.
- Warnings remain for host native access by SQLite and Skiko, one Windows-incompatible Kotlin test name and unstripped graphics, MapLibre and SQLite native libraries. Review toolchain and packaging before distribution. Historical checksum mismatch on three changed inputs is documented in [release review](../../android/app/release/README.md). The replacement ten-entry manifest passed.
- Python 3.12 returned 126 passed plus 47 subtests with no skips. Ruff and pip check passed. pip-audit found no known vulnerabilities in the scanned Python environment. Android dependency vulnerability coverage remains unverified. The repository privacy script observed nine excluded domains in each backup mode, no main INTERNET permission, debug INTERNET present and no logging indicators in its scan. Its stored 216 observations still include eight unnamed and two bad callback or hidden cases. The script reads historical captures. It is not a fresh TalkBack run.
- The synthetic export on macOS ARM64 with TensorFlow 2.22.1 and ai-edge-litert 2.5.0 compared 25 windows. Float32 passed. INT8 reached zero sigma, max absolute sigma error 4.618114 m/s vs 0.15, sigma RMSE 0.970037 vs 0.05 and 26.544174 m maximum synthetic trajectory divergence vs 2.0. Result REJECT_INT8_HOLD_BASELINE. These are export residuals, not driving accuracy. The field ledger returned HOLD with zero qualifying trips. The backend tests used ASGI and mocked upstream transport. No live key or provider traffic was required.

### Offline Android emulator verification

Use a disposable ARM64 API 30 AOSP emulator named CoreTest with GPS and sensors enabled. Target only that serial. The test requires the installed debug pilot and expressly enabled mock locations. The emulator has no default network. Before the mock test, use Manage offline maps to install pilot-1. The opt-in test deliberately skips on other devices or without its argument. Restore appops even after failure.

```sh
export ANDROID_SERIAL=emulator-5584
cd android/app/build/outputs/apk
adb install -r debug/app-debug.apk
adb install -r -t androidTest/debug/app-debug-androidTest.apk
adb shell svc wifi disable
adb shell svc data disable
adb shell am start -W -S -n org.aeronavis.app/.MainActivity
# On a fresh emulator, install the synthetic sample from Manage offline maps.
adb shell appops set org.aeronavis.app android:mock_location allow
adb shell am instrument -w -e syntheticPilot true org.aeronavis.app.test/androidx.test.runner.AndroidJUnitRunner
adb shell appops set org.aeronavis.app android:mock_location default
```

The first two tests passed in 2.267 s. The extended three passed in 14.449 s and again in 15.093 s after corrupt-index rollback. The suite checks opening the history UI, recreation and notification stop, then a GPS test provider with elapsed timestamps. It observes guidance at B, pause without a cue during loss, no resumption on the first two independent fixes and recovery on the third, followed by Stop and the completion screen. The test provider exists only in androidTest. Emulator console geo fix initially reported a timestamp far ahead of elapsed time. Guidance stayed paused. No production gate was relaxed.

Manual emulator checks verified default-off history, persistence of opt-in, an opted-in stop with unknown time, a saved record after cold restart, deletion and an empty list after another restart. Search for Market returned no result, consistent with the one-entry name index. Pragati returned Pragati Maidan and a B–C–A preview with synthetic costs 1 m and 2 m. Artwork spans kilometres. Do not use the distances for navigation. The host-only trip fixture uses compact junctions for physically plausible one-second steps. See [release rollback](../../android/app/release/README.md) and [emulator observations](../validation/performance/PERFORMANCE_EVALUATION_REPORT.md). Neither physical GNSS nor mounted drift was measured.


## Original audit snapshot


29 December 2026 · isolated GitHub source archive of `cc1857a298704f7e591dc1bdfd0eb30ff5d2f5d3` (develop). No private environment file or field traces copied. No emulator, adb, configured SDK, physical reference or live provider session. The fork differs as detailed in the [main audit](AERONAVIS_COMPREHENSIVE_CODEBASE_AUDIT.md). All counts below describe invocations. Overlapping suites must not be added.

## Build ledger

macOS, Temurin 25.0.3, Gradle wrapper 9.1.0. From snapshot `android/`, prepend `./gradlew --offline --configure-on-demand --continue` to each argument list in the table. Android cache offline mode only restricts dependency resolution. The six explicit Exec targets use macOS sandbox-exec network denial. A blocked configuration has no executed tests and no inferred skip count.

| Run | Gradle arguments | Observed |
|---|---|---|
| 1 | `testDebugUnitTest` | BLOCKED · SDK location not found before execution |
| 2 | `:app:assembleDebug` | BLOCKED · SDK location not found before execution |
| 3 | `:app:assembleRelease` | BLOCKED · SDK location not found before execution |
| 4 | `:app:lintDebug` | BLOCKED · SDK location not found before execution |
| 5 | `:app:assembleDebugAndroidTest` | BLOCKED · SDK location not found before execution |
| 6 | `-I app/release/release.gradle :trip-coordinator-tests:releaseJourney :trip-coordinator-tests:offlineTest :feature:region-manager:offlineTest :core:maps:search:offlineTest :feature:preview:offlineTest :feature:driving:offlineTest` | FAIL on clean archive. Driving 4 pass, search, region and preview each report one JUnit initialization failure. Journey 13 run / 7 failed, coordinator offline 11 run / 7 failed. Missing transfer classes. |
| 7 | `:core:storage:regions:test :core:storage:transfer:test :core:maps:search:test :feature:region-manager:test :feature:preview:test :feature:driving:test :feature:diagnostics:test :trip-coordinator-tests:test` | PASS · 89 passed, 0 failed, 0 skipped across eight targets. Scoped JVM build produces runtime jars. |
| 8 | `:core:storage:history:test :feature:summary:test` | FAIL · history:kspKotlin rejects seven synchronous Room DAO methods. Unused nowUtcMs and sessionId diagnostics. Neither history nor summary test body ran. |
| 9 | `:feature:voice-search:test` | PASS · 4 passed, 0 failed, 0 skipped. |
| 10 | `-I ../docs/validation/device-audit/audit.gradle :device-audit:audit` | PASS · JUnit OK (15 tests), isolated in-memory audit. |
| 11 | `-I app/release/release.gradle :trip-coordinator-tests:releaseJourney :trip-coordinator-tests:offlineTest :feature:region-manager:offlineTest :core:maps:search:offlineTest :feature:preview:offlineTest :feature:driving:offlineTest` | PASS on warm build. Journey 13, coordinator offline 11, region 7, search 9, preview 9, driving 4. Zero failures. JUnitCore reports no separate skip total. |

Reproduce run 6 on a fresh archive before run 7. In particular `NoClassDefFoundError: org/aeronavis/storage/transfer/RegionTransfer$SignatureVerifier`, `ArchiveSource` and `RegionTransfer$Failure` appear before the transfer JAR is built. Runtime classpaths are read inside doFirst, while explicit dependencies only build testClasses. Verify a task dependency correction from an empty project build directory. Do not rely on the warm result alone.

Kotlin warned of an always-true condition at GnssMeasurementFuser.kt:60 and a deprecated URL constructor at SaarasTranscribeClient.kt:50. SQLite native loading emitted JDK restricted-access warnings. Address the redundant course guard, validate URI before conversion, and test the SQLite driver against the supported JDK. No warning establishes device failure.

[Android CI run 52356318620](https://github.com/sumittiwari1302/AeroNavis-/actions/runs/52356318620) passed at `9d38c91` using Java 21 and API 36. Its combined step runs `./gradlew --no-daemon clean :app:assembleDebug :app:assembleDebugAndroidTest :app:testDebugUnitTest :app:lintDebug :core:maps:renderer:assembleDebug :core:maps:renderer:testDebugUnitTest :core:maps:renderer:lintDebug`. This builds a test APK. It does not run a device or the whole module graph. No CI pass inferred for a different SHA.

### Supplemental Kotlin verification

In an external scratch directory D, used `./gradlew --offline --configure-on-demand -I "$D/host.gradle" :trip-coordinator-tests:test` twice. The temporary init script below expands the existing coordinator harness to compile pure Kotlin tests without Android framework adapters. It changes no repository file. First run added two probes, second added a third. All assertions passed. Inspect the printed values below for failed behavioral invariants. No comparison probe asserts unsafe behavior as correct. XML is the evidence source for the supplemental run. The fixture output values below are redacted and independent of the host path.

```groovy
gradle.beforeProject { p ->
 if(p.path==':trip-coordinator-tests') p.afterEvaluate {
 def k=p.kotlin.sourceSets.test.kotlin
 k.srcDirs('../../../core/fusion/src/test/kotlin','../../../core/sensors/src/test/kotlin','../../../core/maps/router/src/test/kotlin','../../../core/navigation/src/test/kotlin',new File(p.rootDir.parentFile.parentFile,'probe'))
 k.include('com/aeronavis/core/sensors/**','org/aeronavis/app/research/**','org/aeronavis/app/motion/**','org/aeronavis/app/ManifestTest.kt','com/aeronavis/app/trip/assistance/**')
 k.exclude('**/SensorCaptureAdapter.kt','**/AndroidCapabilityAdapter.kt','**/AndroidThermalAdapter.kt')
 p.tasks.test.workingDir=p.rootProject.file('app')
 }
}
```

Put this file at `$D/probe/com/aeronavis/core/fusion/AuditTest.kt`, with snapshot root `$D/up`. Check XML system-out under `android/app/trip/coordinator/build/test-results/test/`.

```kotlin
package com.aeronavis.core.fusion
import com.aeronavis.core.fusion.nominal.*
import com.aeronavis.core.fusion.measurements.*
import com.aeronavis.core.navigation.quality.*
import org.junit.Test
import com.aeronavis.core.maps.router.*
import com.aeronavis.core.fusion.covariance.*
class AuditTest {
 val state=NominalState(0,EnuOrigin(0.0,0.0,0.0),DoubleArray(3),DoubleArray(3),doubleArrayOf(1.0,0.0,0.0,0.0))
 @Test fun checkPhysics(){
  var s=state
  val p=NominalPosePropagator()
  for(i in 1..100) s=p.propagate(s,i*10000000L,doubleArrayOf(2.0,0.0,9.80665),DoubleArray(3))
  println("MOTION "+s.positionEnu.toList()+" "+s.velocityEnu.toList())
  check(kotlin.math.abs(s.positionEnu[0]-1)<1e-10)
 }
 @Test fun inspect(){
  for((t,x) in listOf(1L to 0.0,0L to Double.NaN,0L to 10.0)){
   val result=GnssMeasurementFuser().fuse(state,0,doubleArrayOf(1.0,1.0),GnssCandidate(t,doubleArrayOf(x,0.0),1.0))
   println("GATE "+result.second+" "+result.first.positionEnu.toList())
  }
  val q=GnssQualityStateMachine()
  q.onObservation(0,0,true,1.0)
  q.tick(3000000000L)
  repeat(3){ println("REPEAT "+q.onObservation(4000000000L,4000000000L,true,1.0)) }
 }

 @Test fun routeAndCov(){
   val edges=listOf(GraphEdge("S","A",1.0),GraphEdge("S","B",2.0),GraphEdge("B","A",1.0),GraphEdge("A","T",1.0))
   fun route(es:List<GraphEdge>,b:Set<Pair<String,String>>) = LocalCarRouter(setOf("S","A","B","T"),es,b).submitRequest(RouteRequest("r",1,"v","S","T"))
   println("BAN "+route(edges,setOf("S->A" to "A->T")))
   println("PARALLEL "+route(listOf(GraphEdge("S","T",10.0),GraphEdge("S","T",1.0)),emptySet()))
   val p=CovarianceMatrix15(DoubleArray(225))
   p[0,1]=1.0
   p[1,0]=1.0
   println("PSD "+p.validate())
 }
}
```

The latest XML set contains 161 methods across 38 suites, including the three probes. That gives 158 repository test methods in this JVM selection. The final coordinator XML includes the extra source sets. Other modules are the standard JVM tasks. Counts below are per latest suite file. The three AuditTest methods include observational probes. They are excluded from product tests.
| Class | Run | Failures | Errors | Skipped |
|---|---|---|---|---|
| PerDeviceAssistancePolicyTest | 3 | 0 | 0 | 0 |
| AuditTest | 3 | 0 | 0 | 0 |
| VehicleYawVerifierTest | 3 | 0 | 0 | 0 |
| RestAlignmentEstimatorTest | 3 | 0 | 0 | 0 |
| CarMotionConstraintTest | 4 | 0 | 0 | 0 |
| HorizontalConfidenceTest | 4 | 0 | 0 | 0 |
| ErrorStateCovarianceTest | 4 | 0 | 0 | 0 |
| CorrelatedModelAdapterTest | 2 | 0 | 0 | 0 |
| GnssMeasurementFuserTest | 3 | 0 | 0 | 0 |
| NominalPosePropagatorTest | 3 | 0 | 0 | 0 |
| LocalCarRouterTest | 3 | 0 | 0 | 0 |
| GuidancePolicyEngineTest | 3 | 0 | 0 | 0 |
| GuidanceLimitsTest | 2 | 0 | 0 | 0 |
| RoadHypothesisScorerTest | 2 | 0 | 0 | 0 |
| GnssQualityStateMachineTest | 3 | 0 | 0 | 0 |
| CapabilityEvaluatorTest | 3 | 0 | 0 | 0 |
| SensorCaptureTest | 2 | 0 | 0 | 0 |
| SensorHealthMonitorTest | 6 | 0 | 0 | 0 |
| SensorTimelineTest | 3 | 0 | 0 | 0 |
| MayuraTranslatorTest | 4 | 0 | 0 | 0 |
| SaarasDestinationSearchTest | 3 | 0 | 0 | 0 |
| VoiceEndToEndIntegrationTest | 1 | 0 | 0 | 0 |
| VoiceNavigationCoordinatorTest | 3 | 0 | 0 | 0 |
| VoiceOfflineFallbackTest | 6 | 0 | 0 | 0 |
| ManifestTest | 2 | 0 | 0 | 0 |
| TripControllerTest | 6 | 0 | 0 | 0 |
| MotionWindowAdapterTest | 3 | 0 | 0 | 0 |
| ResearchRecorderTest | 4 | 0 | 0 | 0 |
| TripCoordinatorTest | 7 | 0 | 0 | 0 |
| TripEstimatorOwnerTest | 5 | 0 | 0 | 0 |
| DiagnosticsControllerTest | 5 | 0 | 0 | 0 |
| DrivingTest | 4 | 0 | 0 | 0 |
| LocalSearchTest | 9 | 0 | 0 | 0 |
| PreviewControllerTest | 9 | 0 | 0 | 0 |
| RegionManagerTest | 7 | 0 | 0 | 0 |
| RegionRepositoryTest | 9 | 0 | 0 | 0 |
| RegionTransferTest | 11 | 0 | 0 | 0 |
| VoiceSearchControllerTest | 4 | 0 | 0 | 0 |

### Independent observations

| Input and oracle | Observed | Interpretation |
|---|---|---|
| Identity body-to-ENU, 100 × 10 ms, (2,0,9.80665) m/s², zero gyro. After gravity cancellation x = ½at² = 1 m and v = at = 2 m/s. | x = 1, v = 2.0000000000000013, other components zero | Pass for constant input only. |
| East residual 10 m, unit prior and measurement variances. Squared normalized residual 100/2 = 50 exceeds 9.21 | Rejected with MAHALANOBIS_SPIKE_REJECTED | Correct diagonal case. |
| Observation 1 ns ahead, or NaN east innovation | Accepted with age −1, or accepted with NaN east output | Invalid. Independent fuser. Caller guards limit exposure. |
| Last accepted t=0, tick 3 s, same healthy t=4 s three times | RECOVERY, RECOVERY, GOOD | One observation counted three times. |
| Top-left covariance [[0,1],[1,0]], rest zero. Eigenvalues +1 and −1 | Valid | Invalid. Negative variance along (1,−1). |
| S→A cost 1, S→B 2, B→A 1, A→T 1, prohibit S→A→T | DISCONNECTED | S→B→A→T costs 4 and is legal. |
| Parallel S→T edges 10 then 1 | Total 1 m, maneuver 10 m | Selected edge lost. |

## Python and proxy

From the isolated root, set D to the parent directory. Python 3.12.14 with NumPy 2.5.5, Torch 2.16.0, pytest 9.2.0, FastAPI 0.170.1, httpx 0.29.0 and uvicorn 0.58.0 in the isolated environment. Excluded `sarvam_test.py` from collection because its top-level SDK invocation sends a real chat request. No keys used.

```sh
uv venv --python 3.12 "$D/venv"
uv pip install --python "$D/venv/bin/python" -r ml/requirements.txt -r backend/sarvam_proxy/requirements.txt pytest pip-audit
export PATH="$D/venv/bin:$PATH" PYTHONPATH=.
unset SARVAM_API_KEY
python -m pytest -q -ra -o 'python_files=test_*.py' --junitxml="$D/results.xml"
python -m unittest discover -s ml/tests -v
python -m unittest backend.sarvam_proxy.test_matrix backend.sarvam_proxy.test_sarvam_proxy
python -m pytest --import-mode=importlib -q -ra -o 'python_files=test_*.py' --junitxml="$D/py.xml"
export PYTHONPATH=.:docs/validation/performance:docs/validation/qualification
python -m pytest --import-mode=importlib -q -ra -o 'python_files=test_*.py' --junitxml="$D/all.xml"
uv pip install --python "$D/venv/bin/python" tensorflow==2.22.1 ai-edge-litert==2.5.0
PYTHONPATH=. python -m unittest discover -s ml/tests/export -v
python -m pytest --import-mode=importlib -q -ra -o 'python_files=test_*.py' --junitxml="$D/final.xml"
ruff check . --statistics
ruff check . --output-format concise
pip-audit --path "$D/venv/lib/python3.12/site-packages" --timeout 8 --progress-spinner off
```

- First pytest aborted on a relative import in test_matrix.py:15. Switching to importlib alone hit missing top-level evaluate_performance and qualify_horizons modules. No passing suites credited for these runs. With the two lookup paths, 118 passed and 1 optional export skipped. Final rerun after installing optional dependencies **119 passed, 0 failed, 0 skipped**, 47 additional subtests and one TestHmacSigner collection warning (fixture has an initializer). Rename fixture to avoid discovery.
- ML unittest ran 61, 60 passed and 1 skipped before optional install. Export alone then ran 13/13. The conversion test passing includes enforcing rejection criteria. Backend 8/8 with mocked transports, including eleven language cases, supported uploads, invalid data, and catalog checks. No live calls or end-user language evaluations. Torch installed but source TCN uses NumPy.
- Ruff failed with three F401s at docs/validation/performance/evaluate_performance.py:14, ml/scripts/car-experiments/run_ledger.py:7 and tools/routing-evaluation/evaluate_routing.py:9. Remove unused imports. pip-audit returned no known findings both before (timeout 6) and after optional dependencies. This covers the resolved host packages only.
| Final pytest group | Cases |
|---|---|
| backend.sarvam_proxy.test_matrix | 6 |
| backend.sarvam_proxy.test_sarvam_proxy | 2 |
| datasets.manifests.holdout.test_seal_holdout | 3 |
| datasets.manifests.pilot.test_reconcile_pilot | 3 |
| docs.validation.field.test_audit_field_cohort | 10 |
| docs.validation.performance.test_evaluate_performance | 6 |
| docs.validation.qualification.test_qualify_horizons | 6 |
| ml.tests.archive.test_archive_reader | 7 |
| ml.tests.archive.test_recorder_compat | 2 |
| ml.tests.car_experiments.test_car_experiments | 3 |
| ml.tests.evaluation.test_promotion_gate | 5 |
| ml.tests.export.test_export_litert | 13 |
| ml.tests.splits.test_partitioner | 3 |
| ml.tests.sync.test_alignment | 11 |
| ml.tests.sync.test_archive_sync | 2 |
| ml.tests.tcn.test_causal_tcn | 4 |
| ml.tests.windows.test_sequences | 11 |
| tools.pack-builder.test_pack_builder | 4 |
| tools.replay.baselines.test_replay_baselines | 2 |
| tools.replay.trip.test_trip_replay | 2 |
| tools.routing-evaluation.test_routing_evaluation | 4 |
| validation.database.test_schema | 10 |

### Additional commands and evidence

- `python3 -u tools/pack-delivery/verify.py -v` passed one local HTTPS integration test in 12.947 s. Offline reopen verified release 1, Pragati, A–B–D–C and ODbL after faults. No commercial endpoint or real region involved.
- `python3 docs/validation/field/audit_field_cohort.py` exited 1 HOLD. Offline and connected counts are zero in open sky, tunnel, fork and thermal. Missing data is not a zero-error observation.
- `python docs/validation/device-audit/check.py` initially failed because the tarball lacks a Git index. Repeated in the snapshot with `GIT_DIR=<checkout>/.git GIT_WORK_TREE=$D/up` using the local tracked path list. 104 source/Gradle files scanned, 0 logging/crash indicators by that heuristic, 216 observations, 8 unnamed, 2 hidden or unexpected callback count, 0 touch bounds under 48 dp. The tracked path set differs from upstream by ml/requirements.txt only. No accessibility pass inferred.
- `python -` with local FastAPI ASGITransport (raise_app_exceptions=False), patched _get_api_key returning a dummy and _upstream_client returning httpx.MockTransport. POST /api/v1/voice/translate with text Test and hi-IN. HTTP 200 upstream with {} returned HTTP 200 and Test, malformed content returned HTTP 500, valid translated_text returned HTTP 200 without caller credentials. Expected controlled upstream error for both malformed cases. Direct deployment access controls remain unknown.
- `python -` direct calls below reproduced other counterexamples. The original first baseline exploration also passed a third argument to run_gnss_only and got TypeError. No claim is based on that invalid invocation.

```python
from tools.replay.baselines.replay import run_constant_velocity
from ml.src.evaluation.promotion.promotion_gate import TripPairedMetrics, evaluate_promotion_gate
from docs.validation.qualification.qualify_horizons import threshold_for_group
g = [dict(source="GNSS", measurement_time_ns=0, arrival_time_ns=2000000000,
          vel_en=[1.,0.], pos_en=[1.,2.])]
print(run_constant_velocity(g, [], [1000000000]))  # ACTIVE at (2,2) before delivery
for ids, value in [(["same"]*5, 2.), (list("abcde"), float("nan"))]:
    trips = [TripPairedMetrics(k,4.,value,1.,1.,1.,1.,0) for k in ids]
    print(evaluate_promotion_gate("audit","t","c",trips,5,True))  # PROMOTE twice
print(threshold_for_group(60,1000.,100.,False))  # 20 m, verify denominator
```

## Accuracy and missing evidence

1. Algorithm checks above cover controlled inputs. Python baseline masking and trip replay are separate implementations. The latter accepts an is_reflected label and never measures the Android classifier. Do not infer false-recovery rates. Host fixture results in the [performance report](../validation/performance/PERFORMANCE_EVALUATION_REPORT.md) include 17.916 µs search p95 over five rows and 0.0027 ms routing p95 on five edges. These are previously reported, not measured anew on Android.
2. The [conversion comparison](../../ml/scripts/export/EXPORT_COMPARISON_REPORT.md) reports synthetic sigma collapse to zero and 26.54 m accumulated drift over 50 s. The audit ran the conversion gate. Those historical numbers are not field errors. [Qualification](../validation/qualification/eligibility_table.json) retains 0 s across all nine combinations. Never infer a usable outage window from propagation alone.
3. Count **eight blocked local validation groups** using five separate SDK commands above, one connected instrumentation group, one combined history/summary downstream group and one live provider matrix. KSP itself failed. Hardware and field campaigns are additional missing evidence, not counted as individual skipped tests. No production APK, on-device inference, measured IMU cadence, jitter, age, heading drift, route error, confidence coverage, energy, thermal, delivery latency, audio focus, pronunciation or translation-quality result exists in this run.
4. Require a versioned signed build, approved graph and fixed mount with passenger-operated synchronized independent RTK-GNSS/INS. Log elapsed measurement and arrival times, PPS offset and drift, reference quality and gaps. Exclude invalid truth. Pair offline/connected open sky, tunnel, urban forks and heat, real and masked losses separately. Include stops, ambiguous exits, slip and reacquisition outliers. Begin at five independent trips per scenario and increase per measured variance. Keep calibration and holdout separate.
5. At equal epochs before animation compare prediction with recovery, bound p95 jumps below 2 m. Compare 60 s endpoint errors to both 5% of travelled reference distance and 20 m for ≥100 m motion, shorter/stopped ≤5 m. Report vector drift, wrapped heading error, time to reacquire and resume, false turns, deviation, suppressed guidance, available fraction and trip-clustered intervals per tier. Report confidence containment lower bound and cohort sizes. Require zero false cues at ambiguous forks.
6. Per [TRD](../TRD.md) measure ≥50 cold starts and queries per tier. Targets 1 s controls, 2 s first labelled map, 250 ms search, 2 s 20 km routes at p95. Separate first fix. Trace 20 Hz poses, 30 FPS and ≤150 ms p95 display age, dropped frames, CPU, peak RSS and battery during ≥30 min. Measure thermal reduction and recovery. Time inference end-to-end ≤15 ms p95 if enabled. For each language compare confirmed names, turn direction, distance units and cancellation against bilingual review, instrument mic-to-confirmation and cue-to-speaker p95 separately.

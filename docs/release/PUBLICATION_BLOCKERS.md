# Release Publication Blockers (`#62`)

**Issue:** `#62` (`[P0 · 32/47] Prepare offline notices and evidence-backed support guide`)  
**Current Decision:** **`HOLD` (Do Not Publish)**

---

## Release build boundary

Release provisioning is offline. The release manifest omits `INTERNET` and the APK permission check stays in force. In a configured build, select a catalog entry in `MainActivity` and import its [signed ZIP](../../tools/pack-builder/README.md#india-catalog-archives) through the document picker. The controller can also reopen a verified installation. Only debug builds can download. No approved public key, licensed regional ZIP or corresponding real catalog digest was supplied. Without the publisher key, the UI reports provisioning unavailable. Run the [APK catalog verification task](../../tools/pack-builder/README.md#verify-distribution-before-publication) with the approved inputs before distribution.

`RegionTransfer.stageIndia` verifies the catalog hash, archive inventory and manifest signature. The installer validates graph, credits and SQLite data before replacing a directory. Every tile needs a unique integer coordinate within its zoom grid. The importer accepts raw or gzip vector tiles with a 4 MiB limit on both stored and expanded size. It checks the layer envelope, names and versions, leaving feature geometry and visual coverage for renderer validation. Benchmark this full scan on each publication candidate. A backup covers interruption between renames in the single app process. Reopening verifies the signed inventory. The release path contains no synthetic fallback. Debug pilot maps remain ineligible for road use.

The main source set provides road and listing search, map pin selection, car route preview and explicit guidance startup. The [Delhi experiment](../../tools/pack-builder/README.md#extended-delhi-build-and-android-check) uses a debug-only key and local data. Verify actual MapLibre layers, glyph coverage, physical access, legal turns and device behavior before approving any region. The foreground service matches live fixes to the pinned in-memory graph and recalculates from a confirmed junction or a uniquely matched directed segment. A moving mid-edge start requires repeated fixes, speed of at least 1.5 m/s, a reported course and an estimated heading within 45 degrees of the segment. The service requires reported speed and bearing accuracies within 0.5 m/s and 10 degrees before supplying course. These thresholds still need field evaluation. The driving screen uses MapLibre with local tiles and an indexed road diagram as a fallback. Precise position markers require a fresh live state. An installed English TTS voice can provide opt-in offline speech. This does not qualify MBTiles rendering, arbitrary address search, mid-edge matching on real roads, large-region performance or route accuracy. Test a licensed signed pack with interruptions, network loss, ambiguous roads, rerouting, arrival and process restart on the release device.

Mounted operation requires explicit parked consent, a rest estimate and repeated forward excitation verified against independent GNSS speed and course observations. `MountedFrame` forms forward/left/up axes from parked gravity and horizontal acceleration, checks heading against the declination-corrected rotation vector and removes parked gyro bias. Three consistent acceleration intervals are required before the next qualifying GNSS seed. Each interval compares integrated horizontal IMU acceleration with the GNSS speed change. A delayed observation older than the fused state is rejected and cannot rewind the filter. Loss of alignment or timing invalidates mounted authority. Thresholds are engineering guards pending measured validation. Precise instructions still require good GNSS.

The unsigned APK content check does not verify a release signer. The release owner must sign the candidate using the approved signing service, verify the expected signer and APK digest, and retain that exact build for the trials below. Keep the zero-second outage horizon and baseline-only ML policy until evidence supports a different decision. Optional provider voice also requires independent privacy and service qualification before inclusion.

## 1. Upstream Evidence & Qualification Blockers

| Blocker | Owner | Current State | Required to Unblock |
| --- | --- | --- | --- |
| `#58` Per-tier release-build performance report | `@rudraabhishek-collab` | `CLOSED` (`HOLD_PENDING_DEVICE_RUN`) | Collect `≥ 50` release-build runs + 30-min drive trials on API 29/33/35 devices ([PERFORMANCE_EVALUATION_REPORT.md](../validation/performance/PERFORMANCE_EVALUATION_REPORT.md)). |
| `#59` Mounted-car field acceptance trials | `@sumittiwari1302` | `CLOSED` (`PENDING_PHYSICAL_DRIVES`) | Complete consented mounted-car field trials and sign off [FIELD_COHORT_LEDGER.md](../validation/field/FIELD_COHORT_LEDGER.md). |
| `#60` Outage horizon qualification | `@shahkhushi0307` | `HOLD_INSUFFICIENT_EVIDENCE` (`0 s`, PR `#170`) | Re-run [qualify_horizons.py](../validation/qualification/qualify_horizons.py) once physical `#58`/`#59` captures are available. |

---

## 2. Accessibility, Privacy & Storage Blockers (`#57`)

From [device-audit README](../validation/device-audit/README.md):
1. **History consent** — The entire row now exposes one checked switch with its label and retention explanation. The 160% font host interaction passed. Verify focus order, spoken state and activation with TalkBack.
2. **Notice selector** — Three vertically stacked full-width buttons passed the host visibility and callback checks. Verify on physical portrait and landscape screens with large fonts.
3. **Room history** — Local clean Android compilation, KSP generation, history and summary host tests passed. Device migration and retention checks still require signed-build evidence.
4. **Device-level privacy checks (`P0`):** Verify Logcat, crash attachments, merged release manifests, backup/restore, and cross-device transfer on physical API 29–36 devices.

---

## 3. Missing Operator & Policy Approvals

- **Operator support & privacy contact:** No verified production support email, privacy custodian contact, or issue-escalation SLA is published yet (see [SUPPORT.md](../../SUPPORT.md) for current GitHub issue channels).
- **Legal & attribution sign-off:** Formal maintainer + policy sign-off on `privacy.txt`, `terms.txt`, and `attribution.txt` is required before any store or APK distribution.

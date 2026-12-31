# Versioned Regional Pack Builder & Signed Manifest (`tools/pack-builder/`)

Deliverables for **Issue `#23` (`[24/70 P0] Prepare a versioned regional pack and signed manifest`)** under Milestone **M2**.

- **Owner:** `@shahkhushi0307`
- **Reviewer:** `@rudraabhishek-collab`
- **Requirements:** `FR-004`, `NFR-003`, `AN-023`, `M2`
- **Related:** [docs/BACKEND_DATABASE_SCHEMA.md](../../docs/BACKEND_DATABASE_SCHEMA.md) · [docs/coverage/RIGHTS.md](../../docs/coverage/RIGHTS.md) · [tools/routing-evaluation/README.md](../routing-evaluation/README.md)

## India catalog archives

Use Python 3.11 or newer. Select `india-car-graph-v1` in the metadata supplied to `build_deterministic_pack`, then call `write_india_archive(pack_dir, destination, signer)` with a new ZIP path. Pin the returned SHA-256 and ZIP length in the bundled catalog. The expansion budget must cover every entry including the signed manifest. Match the catalog region, version and positive sequence exactly.

This profile contains `graph.json`, `tiles.mbtiles`, `ATTRIBUTION.txt`, `manifest.json` and `manifest.sig`. The graph declares its region and version, unique node IDs, edges with metres, one-way and car-access fields, and optional forbidden node triples. The reader verifies the asset hashes and checks SQLite integrity, vector metadata and a populated tile row. Rendering and real route geometry still require independent qualification.

The signed graph requires a `junctions` object keyed by every node ID. Each value has a nonblank `label` and numeric WGS84 `lat` and `lon` in the selected catalog bounds. Encode straight road segments between distinct nodes and include intermediate geometry nodes for bends. Each edge needs `from`, `to`, positive `distance_m`, boolean `one_way` and boolean `car_allowed`. Car edges require an `instruction` for forward traversal and two-way car edges also require a `reverse_instruction`. Use separate one-way edges for asymmetric access. Use `forbidden_turns` triples in travel order. Junction labels and instructions are limited to 180 characters without control characters. Include nonempty credits up to 256 KiB.

Set the reviewed entries in `android/feature/region-manager/src/main/resources/all_india_regions.json` before building. The example catalog is unsuitable for distribution. Run `./gradlew :app:assembleRelease -PindiaPublisherSpki="$PUBLISHER_PUBLIC_SPKI"` from `android/`. With that build installed, import the exact signed archive for the chosen region, select two junctions by label and check the route preview. Live guidance requires precise location and a reliable start near a junction.

Use an external signer implementing `ManifestSigner`. The app expects a base64 RSA SHA-256 PKCS#1 v1.5 signature over the exact canonical manifest bytes, including its newline. The key ID is the lowercase SHA-256 hex digest of the public key's DER SubjectPublicKeyInfo. Supply only that public key as base64 via the Gradle property `indiaPublisherSpki`. Without a configured publisher, the app hides the document picker and refuses to trust packs. No private key belongs in this repository.

### Verify distribution before publication

Place each approved ZIP at `$PACK_ROOT/<region_id>/<version>/pack.zip` outside Git. Run the following from `android/` with an absolute archive root and the approved public key.

```sh
./gradlew :trip-coordinator-tests:verifyIndiaPublication \
  -PindiaPublisherSpki="$PUBLISHER_PUBLIC_SPKI" -PindiaPackDirectory="$PACK_ROOT"
```

This separate task assembles the unsigned release APK, reads its actual catalog, checks every archive through the Android import and reopen logic on the JVM and requests a legal route across one car edge. A missing publisher, invalid signature, bad catalog entry or absent archive blocks qualification. A passing smoke route does not establish map coverage, licensing, rendering or field accuracy. Keep publisher signing keys outside the repository and build environment.

Android host tests invoke the Python builder with a test-only signer and exercise offline import, recovery and rejection of altered data. The original synthetic pilot profile remains restricted to its own reader and tests.

## 1. Synthetic pilot inputs

Each synthetic pilot pack bundles all 9 required assets from the same dated source snapshot:

| Asset Key | Relative Path | Purpose |
|---|---|---|
| `tiles` | `tiles/region_tiles.json` *(or `.mbtiles` in real build)* | Offline vector tiles |
| `style` | `style/style.json` | MapLibre style rules |
| `glyphs` | `glyphs/NotoSans-Regular.pbf` | Bundled offline font glyphs |
| `sprites` | `sprites/sprites.json` | Geometric markers & icons |
| `graph` | `routing/car_graph.json` | Routing graph + turn restrictions |
| `name_index` | `search/names.json` | Local place-name & locality index |
| `car_profile` | `routing/car_profile.json` | Vehicle routing profile parameters |
| `maneuver_text` | `routing/maneuvers_en.json` | Offline maneuver prompt templates |
| `license_credits` | `ATTRIBUTION.txt` | OSM ODbL 1.0, OFL 1.1 & MIT notices |

## 2. Android Reader Compatibility Table

| Manifest Field | Current Contract | Reader Rule |
|---|---|---|
| `schema_version` | `"1.0.0"` | Reject if unsupported |
| `minimum_app_version` | `"0.1.0"` | Reject if `app_version < minimum_app_version` |
| `graph_format` | `"synthetic-car-graph-v1"` *(real engine pending `#14` device trial)* | Reject if reader does not support `graph_format` |
| `release_sequence` | Monotonic integer (`>= 1`) | Reject downgrade (`new_seq < installed_seq`) |
| `manifest.sig` | Detached signature over canonical `manifest.json` | Reject if signature verification fails |

> **Signing Boundary:** Production signing keys must live outside Git and client apps. Synthetic fixtures use an isolated test `ManifestSigner` boundary only.

## 3. Verification Command

```bash
python3 -m unittest discover -s tools/pack-builder -v
```

## Phase 2 Delhi offline road experiment

Use Python 3.12 in an isolated environment to keep the tile encoder dependencies separate from TensorFlow. Supply a local OSM 0.6 XML snapshot of the [Delhi pilot bounding box](https://api.openstreetmap.org/api/0.6/map?bbox=77.234,28.610,77.244,28.618) and its actual acquisition date. This is a single small development extract. Keep the raw file, generated database and archive outside Git. Review the [rights register](../../docs/coverage/RIGHTS.md) before any distribution.

Run from the repository root with an absolute path in `OSM_XML` and an ISO date in `SNAPSHOT_DATE`.

```sh
LAB=$(mktemp -d)
python3.12 -m venv "$LAB/env"
"$LAB/env/bin/python" -m pip install -r tools/pack-builder/requirements-osm.txt
"$LAB/env/bin/python" tools/pack-builder/osm_checks.py -v
"$LAB/env/bin/python" tools/pack-builder/osm_region.py "$OSM_XML" "$LAB/output" --snapshot-date "$SNAPSHOT_DATE"
(cd android && ./gradlew --offline :trip-coordinator-tests:verifyOsmLab :trip-coordinator-tests:test \
  -PosmLabDirectory="$LAB/output" -PosmStart=9006449827 -PosmEnd=6345186416)
```

The endpoints refer to the December snapshot. For a changed snapshot choose retained node IDs from graph.json or omit both properties for the first-edge check. Gradle offline mode needs cached dependencies. Each build generates an ephemeral RSA key and a corresponding test catalog. Use only a locally generated output directory you control. Never trust a publisher key supplied alongside an external archive. The task shares the host import, reopen and routing code with the publication check. It cannot authorize a release.

### Evidence from 31 December 2026

The input XML SHA-256 was `3b77821e30a0e3a1eb0d948b6ef96f047d55b3821e61427a86639c2a2f224323`. The result contained 272 vertices, 285 segments (258 one-way) and eight locally generated MBTiles vector tiles at zooms 14 through 16. The JVM reader rejected the previous build's key. With the matching key and macOS sandbox network access denied, the reader imported the signed pack, reopened it and returned a 41-edge route from Purana Quila Road to Justice Sunanda Bhandare Marg / Sher Shah Road. Its graph distance was 1,179.615 m. No independent ground truth was measured.

The roads layer omits service roads, unsupported access profiles and segments crossing the extract boundary. It preserves intermediate vertices. Labels can repeat. The snapshot supplied no turn restriction relations. Controlled tests cover simple via-node prohibitions and mandatory turns. Unsupported or ambiguous relevant restrictions stop compilation. This profile lacks full legal access interpretation, junction maneuvers, address indexing, buildings and device rendering evidence. Keep it out of vehicle guidance and the production catalog.

### Extended Delhi build and Android check

The same command accepts the [extended Delhi bounding box](https://api.openstreetmap.org/api/0.6/map?bbox=77.230,28.608,77.250,28.624). Keep the snapshot and generated files outside Git. The 31 December extended test used XML SHA-256 `5a23894adc5b0f0923944b60b285815090f9a0d6be375bc8a361fe761fd3e440`. Reuse that snapshot for the endpoint test. A later OSM export can contain different nodes and geometry.

Build from the repository root after generating the pack above.

```sh
(cd android && ./gradlew -PosmLabDirectory="$LAB/output" :app:assembleDebug :app:assembleDebugAndroidTest)
```

The debug APK pins only the lab public key and catalog. The ZIP is a separate import. The instrumentation APK includes its own copy of the ZIP for isolated testing. Release keeps the existing production trust configuration. Never supply a lab key to the release publisher property.

On a disposable Android test device with the debug app installed, copy the ZIP from `$LAB/output/in-del-pragati-lab/<version>/pack.zip` into Downloads. Switch to airplane mode, choose **Import signed pack** and select that ZIP. Use **Check local pack** to reopen after restarting. Tap the map to select a start and a destination, or search for a road, an indexed address or a landmark. Review the displayed road point before accepting the preview. For the extended snapshot try **Purana Quila Road** and **Sher Shah Road**. Several points can share the same name.

The test below checks the real SDK for rendered roads, route and destination features. It needs a connected disposable device in airplane mode with both matching APKs installed. A green host check cannot establish GPU rendering, touch behavior or GPS reception.

```sh
adb shell am instrument -w -e class org.aeronavis.app.OfflineMapDeviceTest org.aeronavis.app.test/androidx.test.runner.AndroidJUnitRunner
```

The same class also drives a controlled wrong turn on the imported graph. It checks the moving camera and position marker, instruction suppression, replacement route and confirmed arrival. Fixes enter at the trip controller, leaving Android location settings untouched. Run this separately from the optional stationary GPS test below. The latter requires precise location permission, enabled GPS and a clear sky. It starts the real trip service for up to 120 seconds and checks receipt of a callback without recording coordinates.

```sh
adb shell am instrument -w -e liveGps true -e class org.aeronavis.app.TripServiceDeviceTest#foregroundServiceReceivesLiveGps org.aeronavis.app.test/androidx.test.runner.AndroidJUnitRunner
```

### Coverage and operating limits

- The extended snapshot produced 876 vertices, 932 segments including 729 one-way segments, 37 searchable listings and 33 vector tiles at zooms 14–16. Additional labels can appear without being routable. Only named or addressed objects with a clear road point within 75 m are indexed. The nearest point may lack a legal entrance. No driveway or access edge is inferred.
- Pin selection rejects points outside the region, candidates more than 35 m away and ties within 2 m. Nearby suggestions use a 500 m radius from the selected start. GPS preview waits up to 15 seconds and requires a fix no older than two seconds with reported accuracy at most 10 m. The trip service independently acquires its own fixes.
- Estimated travel minutes use 35, 30 and 25 km/h for primary, secondary and tertiary roads, 20 km/h for other supported streets and links, and 10 km/h for living streets. These are uncalibrated planning assumptions. They never feed speed limits, fusion or route legality. An unknown class suppresses the estimate.
- MapLibre uses local vector layers named `roads`, `buildings` and `places`. The renderer converts XYZ to TMS and reads the verified SQLite database. Its dedicated HTTP interceptor resolves a digest-specific virtual tile address without forwarding requests. Fonts and their licenses are pinned to the renderer inventory. Buildings include closed ways within the extract. Multipolygon buildings, complete addresses and verified junction turn wording remain outside this lab profile.
- Keep this development pack off public distribution and out of real driving. Use only replay or stationary device checks pending independent qualification.

## Phase 4 offline urban routing benchmark

Use the [Geofabrik Bremen extract dated 30 December 2026](https://download.geofabrik.de/europe/germany/bremen/bremen-261230.osm.pbf) locally. The PBF header timestamp is `2026-12-30T21:21:26Z`. Keep the raw and derived data outside version control. © OpenStreetMap contributors, [ODbL 1.0](https://www.openstreetmap.org/copyright). This is a test workload. Do not publish it as a navigable region.

Run from the repository root with Python 3.12, an Android SDK, cached Gradle dependencies, a dedicated test phone and an absolute path in `PBF`. The two installs replace matching AeroNavis test builds while preserving app data. To reproduce the device run, disable networking on the test phone.

```sh
LAB=$(mktemp -d)
echo "6b758aa994eddf21fa1e684053704869189fead53b3b63b70805a8ce71d97c09  $PBF" | shasum -a 256 -c - || exit 1
python3.12 -m venv "$LAB/env"
"$LAB/env/bin/python" -m pip install -r tools/pack-builder/requirements-osm.txt osmium==4.4.0
"$LAB/env/bin/python" tools/pack-builder/routing_validation.py "$PBF" "$LAB/routing.tsv"
(cd android && ./gradlew --offline -ProutingWorkload="$LAB/routing.tsv" \
  :app:assembleDebug :app:assembleDebugAndroidTest :core:maps:router:testDebugUnitTest \
  :trip-coordinator-tests:test)
adb -d install -r -t android/app/build/outputs/apk/debug/app-debug.apk
adb -d install -r -t android/app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk
adb -d shell am instrument -w -e routingWorkload true -e class org.aeronavis.app.RoutingWorkloadTest org.aeronavis.app.test/androidx.test.runner.AndroidJUnitRunner
```

The generator applies the existing car profile. For this benchmark it excludes unsupported via nodes or member ways and closes junctions that no longer have an unambiguous incoming and outgoing movement. It checks the production turn compiler against directed neighbors derived from source way order. A separate Python search computes integer-millimetre reference distances over the same retained edges. Both searches depend on that graph, so agreement cannot certify source completeness or legal signage.

The device test builds an in-memory router through IndiaRegionRouterBridge and checks direct replies with and without an incoming edge. It measures 50 routes and 50 reroutes from restricted approaches. Each distance must agree with the reference within 0.1 mm. The nearest-rank 95th percentile must be at most two seconds in each group. Time includes route submission and worker reply validation. Loading, map rendering and location acquisition are excluded. The workload is opt-in and belongs only in the instrumentation APK.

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

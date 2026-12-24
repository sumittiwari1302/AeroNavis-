# Offline asset rights register

Reviewed 24 December 2026 for [the pilot](README.md). This records source terms and a proposed compliance approach. No pack was downloaded, built or cleared for public release.

## Evidence by layer

| Layer and source | Permission and required notice | Decision before distribution |
|---|---|---|
| Roads, turn restrictions, addresses and names | [Geofabrik Northern Zone](https://download.geofabrik.de/asia/india/northern-zone.html) lists northern-zone-261201.osm.pbf dated 1 December 2026. [Provider terms](https://www.geofabrik.de/data/download.html) identify OSM data under ODbL 1.0. Credit © OpenStreetMap contributors. | Conditional source selection. Confirm boundary coverage, availability, actual data timestamp and digest at acquisition. The filename date alone cannot establish freshness. [Western Zone](https://download.geofabrik.de/asia/india/western-zone.html) is only a Pune alternative. |
| Clipped roads, compiled routing graph and local name index | Use the same OSM snapshot. Treat each publicly distributed transformed database conservatively as ODbL 1.0. Carry source notices, attribution, license text and the matching data offer. | Block until reader and compiler versions, output rights and a reproducible corresponding database offer are recorded. Do not mix unlicensed search or traffic data. |
| Vector tiles and rendered map | Generate locally from the approved extract. Treat reusable feature tiles as database content. Credit rendered output under the [OSMF attribution guidelines](https://osmfoundation.org/wiki/Licence/Attribution_Guidelines). | Block downloaded public tile archives. Both [raster](https://operations.osmfoundation.org/policies/tiles/) and [vector](https://operations.osmfoundation.org/policies/vector/) endpoints prohibit bulk offline collection. A renderer license grants no tile rights. |
| Map style and maneuver text | Propose original project-authored rules and prompts under the [repository MIT license](../../LICENSE). Retain copyright and permission notice in distributed copies. | Block until authorship, exact revision and all nested resources are checked. A third-party sample style or translated instruction set needs its own license. |
| Fonts and generated glyphs | Candidate [Noto Sans](https://raw.githubusercontent.com/google/fonts/main/ofl/notosans/OFL.txt) and [Noto Sans Devanagari](https://raw.githubusercontent.com/google/fonts/main/ofl/notosansdevanagari/OFL.txt). Both notices credit The Noto Project Authors, 2022, under SIL OFL 1.1. Bundle the complete matching notices. | Block until files and revisions are pinned. Treat subsets and converted glyph packs as modifications pending review of naming, reserved names and OFL conditions. Check [OFL guidance](https://openfontlicense.org/ofl-faq/). Never sell fonts on their own. |
| Icons and sprite sheets | Prefer original geometric markers under MIT. Credit the project and include the MIT notice. Each external symbol needs documented source and terms. | Block unknown sprites, remote icon URLs and unverified artwork. A sheet inherits the obligations of its inputs. |
| Pilot polygon and synthetic graph | Hand-authored repository fixtures, 24 December 2026. Preserve the project MIT notice. | Available for fixture review. No surveyed boundary, real road geometry, imagery or participant data included. |

## Distribution obligations

Follow [ODbL 1.0 sections 4.2 to 4.7](https://opendatacommons.org/licenses/odbl/1-0/) and the [OSM copyright notice](https://www.openstreetmap.org/copyright). The application license does not replace the database license. Keep independently licensed components separate. For public use of a derivative database or a work produced from it, provide recipients the corresponding machine-readable database or the complete alterations or method with additional content. Make the online offer free of charge and specific to the release. A link to a changing upstream extract is insufficient. Preserve redistribution freedoms. If the app restricts installed data, provide a parallel unrestricted copy under the applicable terms.

**Proposed map credit**

> © OpenStreetMap contributors · Open Database License 1.0

Keep the credit visible on the map and accessible from search results and route previews. Link to https://www.openstreetmap.org/copyright when online. Offline, expose Data licences with the license text, origin, source date, transformation summary, actual release-specific data offer and bundled third-party notices. Verify credits after restart without network, with large text and with sheets open.

## Release gate for #23

- Record for every input its origin URL or author, exact version, source date, acquisition date, SHA-256 digest, redistribution authority, transformations, notice path and reviewer. Include build tool and runtime license checks separately.
- Verify the matching ODbL offer using a clean download and compare its version to the pack. Verify every bundled notice without an internet connection. Publish no credentials or private signing material.
- Review applicable [Indian geospatial guidelines](https://dst.gov.in/sites/default/files/Final%20Approved%20Guidelines%20on%20Geospatial%20Data.pdf), current restrictions, sensitive attributes and any boundary depiction with a qualified reviewer before field capture or release. The OSM license alone cannot settle local publication requirements.
- Exclude Google imagery, public tile prefetching and live traffic. Any missing permission, unknown dependency or unresolved attribution blocks the affected asset. If required for navigation or labels, hold the entire pack until cleared or replaced.

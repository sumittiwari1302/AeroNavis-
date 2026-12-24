# Offline car pilot | Pragati Maidan, Delhi

[Issue #3](https://github.com/sumittiwari1302/AeroNavis-/issues/3) · M0 · [FR-004 and NFR-003](../PRD.md) · 24 December 2026

**Select the Pragati Maidan corridor for the first desktop and Android pack trials.** The [pilot polygon](pilot.geojson) is a proposed engineering boundary. It makes no claim about administrative borders, open roads, measured accuracy or current tunnel access. Field collection and public distribution remain on hold.

## Region selection

The [Government of India project description](https://www.pib.gov.in/PressReleasePage.aspx?PRID=1835255&lang=2&reg=48) identifies the tunnel connecting Ring Road and the India Gate approach via Purana Qila Road. This gives us a specific corridor for comparing underground signal loss, ordinary surface travel and exit ambiguity within a small area.

| Candidate | Storage comparison | Reference drives and tunnel access | Labels and alternatives |
|---|---|---|---|
| Pragati Maidan pilot | About 16 km². Smallest proposed clip. | No approved drive or independent tunnel truth yet. Check both portals and permitted travel directions locally. | Test Hindi and English. Compare a tunnel trip with a legal surface alternative using the same endpoints if possible. |
| Wider central Delhi | Proposed 77.19–77.29 E, 28.57–28.66 N, about 98 km². Larger graph and more labels expected. | Same corridor and unresolved access. Requires more reference coverage. | Same script pair with more choices for detours and cross-boundary routes. Use as the larger comparison in #14. |
| Central Pune | Proposed 73.82–73.90 E, 18.48–18.56 N, about 75 km². Separate western extract. | No confirmed tunnel pairing, operator or reference drive in project records. | Marathi and English offer another Devanagari test. Identify legal junction alternatives before adopting this area. |

Areas use a local planar approximation of 111.32 km per degree, scaling longitude by cosine of latitude. Area ranks the proposed footprints only. Road density, zoom levels, fonts and routing indexes determine bytes. No device storage measurement exists yet. Use the same dated source and rendering settings for both Delhi clips. Report compressed, expanded and peak update bytes including the retained version and staging space. If a required approach is clipped, revise and version the boundary before comparing readers.

## Boundary contract

The GeoJSON uses WGS84 decimal degrees in longitude, latitude order. The exterior ring is closed and counterclockwise. The northeast cutout deliberately exposes rectangle-only checks. The polygon includes its edge and vertices. A covered point still needs a legal routable segment. A route must remain inside the boundary along its entire geometry, including between vertices. A graph-building buffer must never expand advertised coverage.

Use [cases.json](cases.json) for both readers. The point at (77.260, 28.625) is inside the rectangle and outside the polygon. The segment fixture has two covered endpoints but crosses the cutout. Return OUTSIDE_COVERAGE before presenting a maneuver. Distinguish this result from no path inside valid coverage.

## Trial handoff

1. **#14 routing.** Adapt the synthetic graph to each reader using directed car edges, positive abstract costs and an incoming-edge-aware turn restriction. The nodes are fictional. Do not snap them to Delhi roads. Compare paths and costs before measuring real extracts. B to C remains legal when starting at B, while A to B to C is forbidden. A to Y has no path. Never bridge components.
2. **#15 rendering.** With egress blocked and caches cold, inspect a local test scene containing English and Hindi labels such as Delhi and दिल्ली. Check shaping, clipping, missing glyphs, map edges and readable credits. Inspect request logs for every style, glyph and sprite fetch. Report missing real-world language tags separately from rendering defects.
3. **#23 and #24 packaging.** Apply the [rights register](RIGHTS.md) and [signed pack rules](../BACKEND_DATABASE_SCHEMA.md). Pin the exact source, polygon, graph, tiles, index, style, glyphs and notices to one immutable version for the whole trip. Fail activation on mixed versions or missing required assets.
4. **#7 and #19 field work.** Propose one permitted portal-to-portal run and a matched surface control. Review current restrictions, closures, legal turnaround options, access for a passenger operator and independent reference continuity before fixing endpoints. Follow the [consent checklist](../../datasets/schemas/consent/PILOT_CONSENT_CHECKLIST.md). Missing truth remains unscored. No participant or real drive location belongs in this fixture.

The [review record](REVIEW.md) separates fixture checks from the remaining field and distribution decisions.

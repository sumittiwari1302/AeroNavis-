# Pilot review for #3

24 December 2026 · AN-003 · FR-004 · NFR-003 · [Selection](README.md) · [Asset evidence](RIGHTS.md)

From the repository root, run `python3 docs/coverage/check_fixtures.py` with assertions enabled. Tested with Python 3.15.2 using only the standard library. The checker reads [the polygon](pilot.geojson) and [expected cases](cases.json) without downloading data.

## Boundary results

The region IDs matched. The single ring passed coordinate range, closure, unique non-closing vertices and counterclockwise winding checks. Its computed bounds matched the declared west, south, east and north values of 77.220, 28.595, 77.265 and 28.630 degrees.

| Case | Expected rectangle / polygon | Observed rectangle / polygon |
|---|---|---|
| Interior | yes / yes | yes / yes |
| Exterior | no / no | no / no |
| Western edge | yes / yes | yes / yes |
| Northeast cutout (77.260, 28.625) | yes / no | yes / no |
| Cutout edge | yes / yes | yes / yes |
| Concave corner | yes / yes | yes / yes |

**Crossing segment.** Expected OUTSIDE_COVERAGE. Both endpoints passed, but the computed midpoint (77.257, 28.623) failed polygon coverage, confirming the expected rejection. This single witness proves the excursion for this fixture. A midpoint inside the polygon cannot establish containment of an arbitrary route. Check the entire line in #14.

## Directed car graph results

| Case | Expected path and cost | Observed path and cost |
|---|---|---|
| One-way forward | A → B, 1 | A → B, 1 |
| No direct reverse | B → C → A, 3 | B → C → A, 3 |
| Forbidden A → B → C | A → B → D → C, 5 | A → B → D → C, 5 |
| Start at B | B → C, 1 | B → C, 1 |
| Disconnected A to Y | No path or cost | No path or cost |

Costs are abstract. These checks establish reference answers for reader trials. They do not test an Android engine, map rendering, actual road restrictions, GNSS accuracy or device storage.

## Manual rights review and handoff

Expected an identified source and credit for each candidate layer, with unresolved evidence preventing distribution. The [register](RIGHTS.md) identifies the ODbL source, proposed MIT assets and OFL font candidates. No compiled pack, corresponding database offer, pinned graphics or converted glyphs were available to inspect. **Distribution is blocked.** This decision is a manual review outcome. Automated enforcement and offline notice visibility remain untested.

- [ ] Peer reviewer `sumittiwari1302` to reproduce the checks and review the proposed boundary and rights evidence before merge.
- [ ] After #3, compare reader behavior in #14 and offline labels and attribution in #15. Record discrepancies before adopting a pack format.
- [ ] Before field use, confirm lawful access and reference coverage. Before distribution, resolve all required asset gates in #23 and verify activation in #24.

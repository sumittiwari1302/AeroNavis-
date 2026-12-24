# AeroNavis | Product requirements

Revision 2 · Proposed for validation · Android phones · Mounted cars

Team members are Sumit Tiwari, Khushi Shah and Rudraabhishek Sharma.

## What a driver should be able to rely on

Download a region before leaving coverage. Find a destination, calculate a car route and follow turns without mobile data. If satellite fixes become unreliable, show how much of the route can still be trusted. Pause directions before guessing which exit the driver took.

The primary user is a commuter passing beneath flyovers. A highway driver crossing a tunnel needs the same behavior over longer distances. Neither a downloaded map nor satellite imagery measures the car's position. No phone-only design can guarantee perfect position, lane, floor or tunnel exit. Publish measured error and availability together for each supported device and condition.

| Internet | Satellite position | Expected experience with a verified pack |
|---|---|---|
| Available | Reliable | Local route and guidance. No cloud correction dependency. |
| Unavailable | Reliable | Same local features. First fix can take longer. No timeout may invent a start point. |
| Either | Weak or absent after a fix | Estimate only within validated limits. Pause ambiguous turns and rerouting. |
| Either | No trustworthy starting fix | Browse, search and plan from a manually chosen start. Wait for a fix to guide. |

Without a pack, explain coverage and offer download or local import. Never advertise readiness based on cached tiles alone.

## Car release requirements

| ID | Driver outcome and acceptance condition |
|---|---|
| FR-001 | Report observed GNSS, accelerometer and gyro capabilities. Distinguish unavailable, unknown and zero for raw measurements, NavIC and pressure. |
| FR-002 | Ask for location at guidance start. Denial or approximate access preserves browsing and planning. |
| FR-003 | Check the mount, estimate stationary bias and verify vehicle alignment in motion before enabling inertial assistance. |
| FR-004 | Verify, install, update and remove a complete region. Render roads, labels and credits after offline restart. |
| FR-005 | Search local names or drop a pin, preview distance and maneuvers, guide and reroute inside coverage with car restrictions. |
| FR-006 | Detect stale, inconsistent and missing fixes. Require consistent evidence before recovery. |
| FR-007 | Estimate motion with a 15-dimensional error-state filter and conditional car constraints. Disable unsupported estimates. |
| FR-008 | Evaluate a temporal convolutional network (TCN) against the baseline. Ship only if it passes the [model gate](RESEARCH_FEASIBILITY_RISKS.md). |
| FR-009 | Show uncertainty, last reliable time and guidance state. Withhold road-specific instructions when plausible roads disagree. |
| FR-010 | Provide parked diagnostics for observed sensor rates, satellite health, mount and thermal limits. |
| FR-011 | End guidance, release resources and offer a deletable local summary distinguishing estimated and unknown distance. |
| FR-022 | Optional online Google 3D satellite exploration, subject to separate [approval and isolation](SYSTEM_DESIGN.md). Never required for guidance. |
| FR-023 | Public website quality and policy requirements are a separate release track. See the [design brief](UI_UX_DESIGN_BRIEF.md). |

## Later decisions

FR-012 requires a separate motorcycle model and riding tests. FR-013 investigates pressure changes without inferring a floor from pressure alone. FR-014 covers optional model distribution and consented telemetry. FR-015 studies camera odometry with privacy and thermal review. FR-016 compares invariant filtering under matched conditions. FR-017 tests external wheel speed as an independent observation.

Exclude FR-018 cloud fusion, FR-019 iOS, FR-020 live traffic, social reports and advertising, and FR-021 unsupervised in-trip model adaptation from this release.

## Proposed quality gates

- NFR-001 follows the [startup, route and frame budgets](TRD.md).
- NFR-002 limits optional inference to 15 ms at p95 on each enabled device tier.
- NFR-003 requires all core scenarios to pass with blocked network access after provisioning, including after reboot. Test accuracy separately.
- NFR-004 requires 30-minute heat and battery trials with safe degradation and no crashes.
- NFR-005 keeps traces off by default and navigation local. No account, tracking or remote configuration required.
- NFR-006 uses API 29 as the proposed floor. Publish supported combinations by measured capability and verify store rules at release.

SM-1 measures recovery jumps, SM-2 measures drift and SM-3 measures session stability. The [validation protocol](RESEARCH_FEASIBILITY_RISKS.md) defines how to report failures. These are targets, with no field results yet.

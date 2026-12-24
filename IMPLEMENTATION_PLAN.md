# AeroNavis | Proposed delivery plan

This document schedules future work. No phase is certified complete by writing a specification.

| Phase | Work and dependency | Exit evidence |
|---|---|---|
| 0 | Agree on region, devices, reference equipment, map rights, privacy and validation thresholds. | Signed-off test protocol and data inventory. |
| 1 | In parallel evaluate routing and rendering on constrained devices, capture timestamped sensor samples and define mount checks. | Reproducible offline search and route trial, sensor timing report and selected engine or documented blocker. |
| 2 | Collect consented pilot drives, verify reference quality, split datasets and test stationary plus in-motion calibration. | Reproducible alignment and held-out trip list. |
| 3 | Establish GNSS-only and inertial baselines, gating, road ambiguity and paused guidance. | Replay report including stops, false fixes and recovery failures. |
| 4 | Integrate verified pack lifecycle, local maneuvers, rerouting, diagnostics and summary controls. | Blocked-network walkthrough after reboot including interrupted updates and missing coverage. |
| 5 | Compare optional TCN with the frozen baseline. | Promote only on measured improvement. Document omission otherwise. |
| 6 | Run independent field, heat, battery, startup, accessibility and privacy checks. | Supported-device table, measured outage horizons and regression report. Limit or pause unsupported guidance. |
| 7 | Separately assess Google 3D terms, SDK, imagery coverage, network disclosure and costs. | Written approval plus fallback tests before enabling. Core release remains independent. |
| 8 | Independently prepare public pages and policies. | Verified organization, contact details, domain, legal review and WEB-01 through WEB-07 evidence. |

## Proposed ownership

Sumit Tiwari leads calibration, estimation, reference instrumentation and recovery tests. Khushi Shah leads dataset integrity, modelling and held-out evaluation. Rudraabhishek Sharma leads Android, offline mapping, storage, performance and web readiness. Assign an accountable policy reviewer and domain owner before publication.

## Review and rollback

Keep main protected. Link each change to a requirement and test fixture, require a peer review, and retain release-build device results alongside automated checks. Record app, model, pack, graph and test versions. Never attach identifiable raw drives to public issues. A failed update keeps the last verified region. A failed model returns to baseline. A failed positioning gate disables affected guidance and preserves manual planning.

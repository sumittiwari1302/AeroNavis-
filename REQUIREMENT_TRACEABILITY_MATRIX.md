# AeroNavis | Requirement traceability

Product checks remain planned. The [host reference](docs/development/DATABASE_SETUP.md) exercises selected SQLite constraints only. See the [source and gap audit](docs/development/REPOSITORY_AUDIT.md) for implementation status. IDs come from the [PRD](PRD.md), phases from the [delivery plan](IMPLEMENTATION_PLAN.md) and acceptance thresholds from the [field protocol](RESEARCH_FEASIBILITY_RISKS.md) and [technical requirements](TRD.md).

| ID | Phase | Component and verification evidence |
|---|---|---|
| FR-001 | 1 | Capability report from phones with and without gyro, raw GNSS and observed NavIC. |
| FR-002 | 1, 4 | Deny, approximate, revoke, disable location and stop service. Verify planning remains available. |
| FR-003 | 2 | Stationary, moving, rotated, reversed and slipped mounts. No inertial guidance before alignment. |
| FR-004 | 1, 4 | [Pack manager](BACKEND_DATABASE_SCHEMA.md) rejects corruption, insufficient space and schema mismatch. Restart offline with labels intact. |
| FR-005 | 1, 4 | [Engine comparison](TECH_STACK_DECISION_MATRIX.md) and local search, pin, maneuver, reroute and boundary fixtures. |
| FR-006 | 3 | [State transitions](SYSTEM_DESIGN.md) for late, missing, reflected and recovered fixes. |
| FR-007 | 3, 6 | Verify rotations, gravity cancellation, covariance reset, timing gaps and independent trajectory error. |
| FR-008 | 5 | Compare baseline, float and quantized trials. Test timeout fallback. Record promotion decision. |
| FR-009 | 3, 6 | Replay parallel roads and stacked exits. Check calibrated bounds, hidden arrow and paused instructions. |
| FR-010 | 4 | Compare displayed rates with timestamps. Check thermal and unavailable states. |
| FR-011 | 4 | [End trip](APP_FLOW.md) with partial tracking and full disk. Verify totals, deletion and expiry. |
| FR-012 | Later | Require motorcycle lean and vibration trials. |
| FR-013 | Later | Compare pressure against surveyed elevations under changing weather. |
| FR-014 | Later | Test signed update rejection, opt-out and server retention. |
| FR-015 | Later | Review camera consent, low light, heat and power. |
| FR-016 | Later | Compare invariant filter with identical masks and initial states. |
| FR-017 | Later | Verify wheel speed timing, disconnect and slip handling. |
| FR-018, FR-019, FR-020, FR-021 | Excluded | Review scope for cloud inference, iOS, live or social features and in-trip adaptation. |
| FR-022 | 7 | Verify provider approval, real 3D coverage, attribution, failure recovery and no offline content reuse. |
| FR-023 | 8 | Review [page inventory and policies](UI_UX_DESIGN_BRIEF.md). Archive WEB-01 domain and security, WEB-02 consent and alerts, WEB-03 forms, WEB-04 indexing, WEB-05 speed, WEB-06 accessibility and WEB-07 interaction results. |
| NFR-001 | 6 | Cold launch, first labelled map, routing and pose-to-frame traces per tier. |
| NFR-002 | 5 | Per-device inference p95 and cold initialization cost if enabled. |
| NFR-003 | 4, 6 | Offline restart, blocked egress, identical input replay and paired drives. |
| NFR-004 | 6 | Thermal and battery report including reduced frame rate, safe pause and recovery. |
| NFR-005 | 2, 4, 6 | Inspect network capture, backups, exports, crash logs and deletion. |
| NFR-006 | 1, 6 | Test minimum API and current release devices. Verify target SDK and service rules. |
| SM-1, SM-2, SM-3 | 6 | Attach recovery, drift, availability and stability distributions with sample sizes and exclusions. |

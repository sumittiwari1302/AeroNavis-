# Consent & Data-Source Verification Cases (Issue #2)

These verification cases validate the decision matrix and consent boundaries before pilot data collection begins.

---

## TC-01: Sample with Unclear Redistribution Rights

- **Scenario:** A contributor proposes adding a third-party driving IMU/GNSS CSV trace found online without an explicit open license or redistribution permission into `datasets/` or a public test fixture.
- **Expected Result:**
  1. The source is classified **EXCLUDED** in [DATA_SOURCE_DECISION_MATRIX.md](DATA_SOURCE_DECISION_MATRIX.md).
  2. The sample **cannot** enter any public fixture, training split, or repository commit.
  3. Only synthetic fixtures (MIT-licensed) or team-consented pilot drives (private custody) are permitted.
- **Observed / Documented Behavior:** Enforced by policy in [DATA_SOURCE_DECISION_MATRIX.md](DATA_SOURCE_DECISION_MATRIX.md) and `.gitignore` (`datasets/raw/`, `datasets/processed/`).
- **Limitation:** Automated CI does not yet inspect external URLs; peer review and `CODEOWNERS` (`@shahkhushi0307`) enforce this gate on PRs.

---

## TC-02: Driver Declines Research Recording

- **Scenario:** During a pilot setup, a driver declines research sensor recording (`consent_granted = false`), while optionally leaving local trip summary history enabled or disabled.
- **Expected Result:**
  1. **No research archive file** is created in app-private storage, and no Keystore research recording session is started.
  2. Browsing, offline routing, and (if separately enabled) local `navigation_session` trip summaries continue to function independently.
  3. A database/storage read error is never treated as opt-in (`docs/security/DATA_SECURITY.md`).
- **Observed / Documented Behavior:** Specified in [PILOT_CONSENT_CHECKLIST.md](PILOT_CONSENT_CHECKLIST.md) §2–3; Android implementation will be verified in `#10` and `#13` (M1).
- **Limitation:** Runtime Android enforcement awaits M1 implementation (`#10`, `#13`).

---

## TC-03: Fictional Trip Denial & Withdrawal/Deletion Walkthrough (`drive-pilot-fictional-001`)

- **Scenario:** A fictional pilot drive `drive-pilot-fictional-001` was recorded with opt-in consent on `2026-01-10` (expiry `2026-02-10`), exported once for evaluation, and the driver withdraws consent on `2026-01-15`.
- **Controlled Copies Identified & Deletion Owners:**

| Copy ID | Location (Fictional) | Deletion Owner | Action Required on Withdrawal |
|---|---|---|---|
| **Copy 1** | Capture phone app-private encrypted storage (`files/research/drive-pilot-fictional-001.enc`) | Device Operator / `@rudraabhishek-collab` | Increment `consent_generation`, delete encrypted file and any orphan staging files, revoke/discard per-archive key if applicable. |
| **Copy 2** | Encrypted staging transfer medium (`staging/drive-pilot-fictional-001.enc`) | Device Operator | Delete staging archive immediately after ingest verification (or immediately upon withdrawal). |
| **Copy 3** | Custodian evaluation workspace (`eval_private/drive-pilot-fictional-001/`) | `@shahkhushi0307` (Dataset Custodian) | Delete raw trace, preprocessed windows, and split references; record completion date in private custody register. |

- **Expected Result:**
  1. All 3 controlled copies are deleted and verified absent.
  2. `drive-pilot-fictional-001` is removed from active training/evaluation manifests and cannot be re-ingested.
  3. No raw coordinates or participant identity appear in GitHub issues, PRs, or logs.
- **Observed / Documented Behavior:** All controlled copies and deletion owners are explicitly accounted for in [PILOT_CONSENT_CHECKLIST.md](PILOT_CONSENT_CHECKLIST.md) §4–5.
- **Limitations:**
  1. File deletion is logical at the OS/filesystem level; flash wear-leveling and SQLite journals preclude a physical overwrite guarantee (`docs/database/DATA_LIFECYCLE.md`).
  2. End-to-end automated deletion on Android devices will be tested in M1 (`#10`, `#13`) and M5 (`#52`, `#57`).

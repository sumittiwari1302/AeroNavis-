# Blank Pilot Consent, Withdrawal, Deletion & Export Checklist

> **Privacy Rule:** Keep this file as a **blank template** in Git. **Never commit signed forms, participant names, contact details, device identifiers, or actual drive recordings to GitHub.**

---

## 1. Roles, Custody & Pre-Collection Decisions

| Role | Accountable Owner | Responsibility |
|---|---|---|
| **Dataset Custodian** | `@shahkhushi0307` (Khushi Shah) | Approves pilot intake, verifies consent IDs, enforces split isolation, coordinates withdrawal/deletion across evaluation copies. |
| **Instrumentation & Calibration Lead** | `@sumittiwari1302` (Sumit Tiwari) | Verifies RTK/INS reference sync, mount checks, and sensor timestamp integrity. |
| **Device / Capture Lead** | `@rudraabhishek-collab` (Rudra Vashishth) | Verifies app-private encrypted storage, Android Keystore key protection, and backup/log exclusions. |
| **Driver / Participant** | Pseudonymous `participant_code` (kept offline in private custody) | Grants or declines explicit research consent; may withdraw at any time without affecting normal navigation. |

### Decisions Required Before Pilot Collection Begins
- [ ] Pilot region and routes selected (`#3`).
- [ ] Independent RTK/INS reference protocol signed off (`#7`).
- [ ] Encrypted app-private storage + Android Keystore protection verified (`docs/security/DATA_SECURITY.md`).
- [ ] Retention expiry date set at intake (e.g., `YYYY-MM-DD`, max retention window defined before collection).
- [ ] Stable pseudonymous `drive_id` format agreed (e.g., `drive-pilot-<region>-<seq>`, never containing driver name, phone number, or home address).

---

## 2. Separation of Research Consent vs. Trip Summary History

Per [BACKEND_DATABASE_SCHEMA.md](../../../docs/BACKEND_DATABASE_SCHEMA.md) and [DATA_LIFECYCLE.md](../../../docs/database/DATA_LIFECYCLE.md), **research recording consent** and **local trip summary history** are strictly independent:

| Control | Default State | Storage & Encryption | Independence Rule |
|---|---|---|---|
| **Local Trip Summary** (`privacy_preferences.history_enabled`) | **OFF** | Local Room `navigation_session` (summary metrics only; 30-day max expiry; immediate user delete) | Enabling/disabling trip history **never** enables research sensor recording. |
| **Research Sensor Recording** | **OFF** | Separate app-private encrypted archive (Android Keystore-backed key; excluded from backups/logs/analytics) | Declining research recording **must not** block browsing, offline routing, or optional trip summaries. |

---

## 3. Pre-Drive Permission Checklist (Blank)

- **Drive ID (`drive_id`):** `__________________________` *(pseudonymous, stable)*
- **Participant Code:** `__________________________` *(mapping stored offline only)*
- **Capture Date (UTC):** `YYYY-MM-DD`
- **Retention Expiry Date (UTC):** `YYYY-MM-DD`

Before starting recording:
- [ ] Driver informed of what is recorded (raw IMU timestamps, GNSS fixes/status, reference RTK/INS, mount metadata) and that traces are **not anonymous**.
- [ ] Driver informed that declining recording produces **no archive** and does not affect app use.
- [ ] Driver informed of the exact retention expiry date and how to request withdrawal/deletion.
- [ ] Explicit opt-in recorded for **this** pilot session (`consent_granted = true` + `consent_generation` captured at trip start).
- [ ] Verified Keystore key availability and sufficient private storage (if unavailable, **refuse recording** per `DATA_LIFECYCLE.md`).
- [ ] Verified backup exclusion (`allowBackup` / Android 12+ cloud & device transfer rules) and log redaction active.

---

## 4. Controlled Export Checklist (Blank)

- **Export ID:** `__________________________`
- **Drive IDs Included:** `__________________________`
- **Approved Recipient (Named Access Only):** `__________________________`
- **Export Timestamp (UTC):** `YYYY-MM-DDTHH:MM:SSZ`

Before exporting an encrypted archive from the capture device:
- [ ] Confirm `consent_granted == true` and current date `< retention_expiry_utc`.
- [ ] Confirm export uses deliberate user/operator action over an encrypted channel (no background upload).
- [ ] Log every controlled copy location in the private custody register (never in Git):
  - Copy 1: Capture device app-private encrypted directory
  - Copy 2: Encrypted staging transfer medium (deleted after verified ingest)
  - Copy 3: Custodian evaluation workspace (`@shahkhushi0307`)
- [ ] Strip any incidental system identifiers not required for `drive_id` alignment.

---

## 5. Withdrawal, Expiry & Deletion Checklist (Blank)

Triggered when a driver withdraws consent **or** when `retention_expiry_utc` is reached:

- **Request / Trigger ID:** `__________________________`
- **Target `drive_id`:** `__________________________`
- **Trigger Type:** `[ ] Driver Withdrawal` / `[ ] Retention Expiry`
- **Date Received (UTC):** `YYYY-MM-DD`

Deletion steps across every controlled copy:
- [ ] **Device App-Private Archive**: Increment `consent_generation` / revoke local key, remove encrypted archive file, verify zero orphan staging files. *(Owner: Device Operator / `@rudraabhishek-collab`)*
- [ ] **Staging / Transfer Medium**: Delete any exported archive on transfer storage. *(Owner: Device Operator)*
- [ ] **Custodian Evaluation Workspace**: Delete raw/preprocessed files and derived windows for `drive_id`; log deletion date in private custody register. *(Owner: `@shahkhushi0307`)*
- [ ] **Downstream Check**: Confirm `drive_id` is excluded from future training/eval manifests and no raw coordinates remain in logs or crash attachments.
- [ ] **Limitation Noted**: Deletion is logical at the filesystem/SQLite level; flash wear-leveling precludes a physical overwrite guarantee (`DATA_LIFECYCLE.md`).

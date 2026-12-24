# Data security review

Design controls below require Android and release verification. Read the repository security policy before reporting a vulnerability. Use a verified private channel. Never publish user traces or security reports as sample issues.

| Threat | Required control | Evidence before release |
|---|---|---|
| Shared files, cloud backup and device transfer | Use private storage. Explicitly exclude database, journals, preferences, maps, artifacts and recordings in legacy backup rules and Android 12+ cloud and device transfer rules. Prefer no-backup directories for private files. | Test restore and device migration with synthetic marker data. Check OEM behavior. [Backup documentation](https://developer.android.com/identity/data/autobackup) explains why allowBackup alone is insufficient. |
| Lost device or diagnostic leak | Minimize stored data, use credential-protected internal storage, keep raw recordings separately encrypted with keys protected by [Android Keystore](https://developer.android.com/privacy-and-security/keystore). Deny access on key loss. | Verify no raw coordinates, timestamps linked to identity, tokens, query parameters or sensor files enter logs, backups, screenshots in reports, crash payloads or analytics. Room by itself provides no extra file encryption. |
| Corrupt region or unexpected downgrade | HTTPS, pinned verification trust roots with rotation, signed version metadata, digest and compatibility checks. Enforce path and extraction limits. | Reject wrong signature, incompatible graph, truncated payload and stale validator. Current snapshot stays usable. |
| Unauthorized data access | Bind query parameters. Restrict DAO access to repository code. Disable exported data components by default. No client DB credentials or privileged SDK keys. | Test unexpected URI grants, failure paths and concurrent deletion. Check the release manifest and packaged assets. |
| Identity or cross-user leakage | No accounts now. Future API checks actor, owner and session status on each operation. Separate service and schema-owner roles. | Negative tenant tests, revocation, redaction and deletion evidence required before launch. |
| Sensitive commits | Exclude local files and review staged changes. Scan changes and history with approved secret detection tooling. Rotate exposed credentials and report privately. | Record scanner scope and false positives without including candidate values. Review dependencies before use. |

Consent to history is independent of research, website cookies and potential future cloud sharing. Persist only the minimum device-local decision. Never treat a database error as opt-in. When the device cannot open private storage, pause affected features safely. Avoid deleting user data as an automatic migration fallback.

[Data lifecycle](../database/DATA_LIFECYCLE.md) · [Authentication flows](../authentication/AUTH_FLOW.md)

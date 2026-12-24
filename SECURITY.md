# Security Policy

## 1. Supported Versions

AeroNavis is currently in the **planning and specification stage (Revision 2 — documentation only)**. No application binaries, region pack distributions, or backend services have been released yet.

| Version / Stage | Supported | Notes |
|---|---|---|
| `main` (Planning & Documentation) | Active | Specification and community governance files |
| Released Android / Backend builds | Not yet released | Will be listed here once initial releases ship |

## 2. Reporting a Vulnerability Privately

**Do NOT open a public GitHub issue for undisclosed security or privacy vulnerabilities.**

> **MAINTAINER ACTION REQUIRED:** Enable GitHub Private Vulnerability Reporting in **Repository Settings → Security → Code security and analysis** and/or configure a dedicated security contact email address, then update this section with the exact reporting link or address.

Until a private reporting channel is published here, contact the maintainers privately through an official private channel rather than posting exploit details, credentials, or sensitive traces publicly.

### What to Include in a Report

Please include as much of the following as possible:
- Affected component, document, or planned interface (e.g., Android app, pack verification, Room storage, ML export, or future API/website)
- Clear description of the vulnerability or privacy exposure
- Steps to reproduce or proof-of-concept (without using real user location data)
- Potential impact (for example, pack tampering, credential exposure, location leakage, or unsafe guidance behavior)
- Suggested remediation, if you have one

### What Not to Disclose Publicly

- Unpatched vulnerabilities or exploit payloads
- Private keys, signing keys, API keys, or tokens
- Real user location traces, device identifiers, or unredacted crash logs

## 3. Maintainer Response Process

> **MAINTAINER ACTION REQUIRED:** Confirm target acknowledgement and triage timelines before publishing SLAs.

Maintainers will acknowledge private reports, investigate the affected component, coordinate a fix and verification tests, and publish a coordinated disclosure only after a mitigation is available.

## 4. Security and Privacy Guidance for Contributors

### Secrets and Credentials
- Never commit API keys, signing keys, passwords, tokens, or `.env` files with real credentials.
- Region pack signing keys must stay outside client applications ([docs/BACKEND_DATABASE_SCHEMA.md](docs/BACKEND_DATABASE_SCHEMA.md)).
- Restrict any future public SDK keys (such as optional Google Maps 3D keys) by API and Android app identity ([docs/UI_UX_DESIGN_BRIEF.md](docs/UI_UX_DESIGN_BRIEF.md)).

### Dependency Security
- Keep dependencies minimal, pinned, and reviewed before adding them to Android, Python, or web manifests.
- Do not introduce unrequested dependency upgrades or unvetted binary blobs in pull requests.

### Location, Sensor Data, and Pack Integrity
- **Offline pack verification**: Region packs must verify cryptographic signatures, SHA digests, path-traversal safety, and schema/version compatibility before activation ([docs/BACKEND_DATABASE_SCHEMA.md](docs/BACKEND_DATABASE_SCHEMA.md)).
- **Location & sensor privacy**: Keep traces off by default, exclude sensitive files from backups/logs/analytics/crash reports, and never attach identifiable raw drives to public issues or PRs.
- **Fail-closed safety**: Estimator non-finite states, missing permissions, or failed pack integrity checks must fail closed and pause affected guidance rather than inventing positions.

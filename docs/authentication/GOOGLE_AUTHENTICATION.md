# Google identity decision

**Status: deferred.** The [PRD](../../PRD.md) requires navigation without accounts. No registration, profile collection, login prompt, Google project or identity dependency is proposed for the car release. Optional satellite imagery is independent of personal Google identity.

| Approach | Assessment |
|---|---|
| [Credential Manager with Google](https://developer.android.com/identity/sign-in/credential-manager-siwg) | Preferred Android entry point if approved. Platform support includes the proposed API 29 floor. Confirm provider and Google Play services availability on actual phones. Keep guest navigation available without a provider. |
| [Google Identity Services and OIDC](https://developers.google.com/identity/openid-connect/openid-connect) | A web client or supported browser flow is separate from Android native credentials. Use provider-supported sign-in for the actual surface. No embedded password form or web SDK in the Android UI. No additional Google API permission required for sign-in. |
| [Firebase Auth](https://firebase.google.com/docs/auth/android/google-signin) | Supported Android integration still uses Credential Manager. Managed user lifecycle can reduce operations. Adds a separate identity and token trust domain. [Pricing](https://firebase.google.com/pricing) lists a 50k MAU no-cost allowance for applicable Identity Platform sign-in tiers. Check provider-specific billing. Unnecessary without account use cases. |
| [Server verification](https://developers.google.com/identity/gsi/web/guides/verify-google-id-token) | Complements the Android credential UI. Prefer supported verifier libraries in a future FastAPI service, with server-owned sessions and authorization. Budget API hosting and abuse protection. |

## Optional future identity model

Treat authentication as proof of identity and authorization as permission to a specific action. A Google credential does not grant access to a database row. Minimum optional PostgreSQL design below is a review contract only. No live schema, migration or credentials exist.

| Proposed table | Fields, keys and indexes | Ownership and lifecycle |
|---|---|---|
| account | id UUID PK, issuer TEXT, subject TEXT, status TEXT checked active or deleting, created_at and updated_at TIMESTAMPTZ. All required. Unique (issuer, subject). | Identity service only. Normalize Google's accepted issuer spellings after verification. Use sub as subject. No email lookup, profile copy or device ID. Reject deleting principals. |
| app_session | id UUID PK, account_id UUID FK to account with cascade delete, token_digest BYTEA unique, created_at, updated_at, expires_at, last_used_at TIMESTAMPTZ required, revoked_at TIMESTAMPTZ nullable. Index account_id and expires_at. Require expiry after creation. | Session service writes one row per login. Store only a digest of an opaque application credential. Revoke on sign-out, expire and purge. Cascade on account deletion. |

One account can have many sessions. No user-data table is authorized. Do not add a profile, saved-place table or synchronization log until the product specifies data fields and purposes. Ephemeral single-use sign-in challenges need an atomic, expiring server store shared across instances. Separate runtime and migration permissions. If approved, enforce owner filters using the authenticated account and a non-owner role. Test cross-account denial and pooled connection isolation. Set a backup expiry and deletion replay procedure before enabling accounts.

[Lifecycle and failures](AUTH_FLOW.md) · [Future synchronization boundary](../architecture/OFFLINE_SYNC_ARCHITECTURE.md)

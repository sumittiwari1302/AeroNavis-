# Conditional sign-in and session lifecycle

This is a future design review. There is no authentication route in the app today.

1. **Choose sign-in.** Only an explicit account action starts this flow. Register the Android package and signing certificate separately for each environment. Use the backend web client ID as the intended audience. The client ID is public. Client secrets never ship in an APK.
2. **Request a challenge.** Over TLS obtain a short-lived, single-use server challenge bound to the login attempt. Pass the nonce to [Credential Manager](https://developer.android.com/identity/sign-in/credential-manager-siwg-implementation). Offer an explicit Google button and account choice if no authorized account is available. Cancellation, provider absence and offline operation return to guest mode.
3. **Verify the identity.** Exchange the Google ID token and challenge handle once over HTTPS. Use the [Google verifier](https://developers.google.com/identity/gsi/web/guides/verify-google-id-token) with trusted key rotation, signature validation, Google issuer allowlist, exact configured audience and expiry checks. Check nonce, nonempty sub and authorized party where applicable. Consume the challenge atomically. Reject replay or unverifiable keys. Never trust a supplied email, user ID or decoded token without verification.
4. **Resolve account.** Atomically find or create the unique verified issuer and subject pair. Repeated sign-in must not create duplicates. Do not link by email. Reject disabled or deleting accounts. Discard the Google ID token. No Google refresh token is needed.
5. **Create an application session.** For the first version use an opaque memory-only bearer credential, server-enforced 15-minute idle timeout and one-hour absolute lifetime as proposed defaults. Require new sign-in after expiry or process loss. No refresh credential on disk. A future persistent session would require separate review of rotation, replay handling and [Keystore](https://developer.android.com/privacy-and-security/keystore) protection.
6. **Authorize every request.** Resolve the live session, status, actor and resource ownership on the server. Scope list, update and deletion queries to that actor. Never accept an owner override. Return 401 on invalid sessions and deny unauthorized access with 403 or a non-disclosing 404. Log coarse failure categories only. Never retry a failing login indefinitely.
7. **Sign out or switch.** Revoke the current server session online, clear local session and account-bound caches, cancel requests and call Credential Manager clearCredentialState. This clears provider state for the app. It does not delete a Google account. Offline sign-out clears local state immediately. Server revocation is unconfirmed until expiry or another authenticated revoke action. Ignore late responses from a previous account.
8. **Delete account.** Require online recent reauthentication and confirmation. Provide in-app and external deletion paths per [Google Play requirements](https://support.google.com/googleplay/android-developer/answer/13327111). Block access, revoke every session and delete linked objects and rows idempotently. Confirm only after completion. Retry partial cleanup server-side. Separate any mandatory retention from active use. Prevent restoration from reactivating deleted data. Offer independent deletion of local guest history without forcing map removal.

## Proposed API boundary, only after approval

| Request | Preconditions and result |
|---|---|
| POST /v1/auth/challenges | Rate limited. Return opaque attempt handle and nonce with expiry. |
| POST /v1/auth/google | Verify as above. Return an expiring app session and minimal internal account identifier. |
| GET /v1/me | Active session. Return own account status only. |
| DELETE /v1/session | Revoke current credential and discard local session state. |
| DELETE /v1/me | Fresh verified identity matching the session. Acknowledge pending erasure separately from completion. |

Apply cache prevention to credential responses, size limits, rate limits and sanitized errors. Use [session management guidance](https://cheatsheetseries.owasp.org/cheatsheets/Session_Management_Cheat_Sheet.html). Test cancellation, wrong audience, expired or forged token, replay, cross-user requests, logout while offline, server revocation, duplicate deletes and stale responses before enabling any endpoint.

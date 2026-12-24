# Offline operation and synchronization boundary

The car MVP has no user replica. No outbox, sync service, login gate, database server or connectivity wait belongs in the trip path. Manual search and routing require a verified local region. Live guidance still requires a trusted starting fix. A network change cannot establish position. Pack refresh is a one-way, user-controlled download. [Lifecycle](../database/DATA_LIFECYCLE.md) covers interrupted updates.

| Event | Current MVP contract | Only if account sync is approved later |
|---|---|---|
| First sign-in | No sign-in. Start in guest mode. | Establish identity, choose data categories explicitly and create an isolated namespace. Never import guest data implicitly. |
| Navigate offline | Pin the local snapshot. Keep motion processing and optional inference independent of storage workers. | Expired session only pauses protected requests. |
| Save a place offline | No saved-place feature. A manual pin is transient. | If approved, transactionally store the place and pending mutation under one account. |
| Internet returns | Do not upload. Resume an authorized pack job only against a matching validator. | Schedule constrained background work. Check actual server response, retry transient errors with capped jitter and respect Retry-After. |
| Second device | Separate guest data. | Fetch only authorized categories by server cursor. Never transfer calibration, sensor data or local history automatically. |
| Concurrent edits | No shared records. | Require expected revision. On conflict retain both edits for resolution. Deletion wins over stale edits. |
| Sign out or switch | No account state. Local history remains user-controlled. | Cancel account jobs, clear namespace and credentials, refuse stale responses and warn about unsent changes before discarding them. |
| Account deletion | Local Delete history and Remove region are separate. | Confirm server deletion online, revoke all sessions, remove payloads and block resurrection from stale devices. |

## Conditional delivery contract

Any future queue must be independent of the estimator. Use an account-scoped immutable mutation ID and payload fingerprint. Return the previous result for identical retries and reject reuse with different content. Apply changes and cursor advancement together. Track last successful sync separately from the last attempt. A 401 suspends until new authentication, a 403 denies the operation, a conflict pauses that row, and invalid data requires correction. Prevent replay after sign-out with a session generation check. Define tombstone lifespan, full resync for stale cursors, device revocation and backup deletion windows before enabling writes. Test reconnect, duplicate delivery, two-device conflict, deletion and late responses with synthetic tenants.

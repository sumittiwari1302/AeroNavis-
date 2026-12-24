# Persistence lifecycle

## Region publication and rollback

1. Check signed sequence against the trusted floor and verify free space for both versions. Record the durable checkpoint after writing and flushing a bounded chunk. Discard unverifiable partial bytes when the validator changes. Pause on low storage. Explicit cancellation removes staging bytes and the transfer row.
2. Verify archive signature, digests, containment, compatibility, label rendering, offline search and a restricted route. Rename within the same filesystem to an immutable unique directory. A file move and a database commit cannot be one atomic operation.
3. In one database transaction insert the verified version, switch the active pointer, retain the sequence floor and remove the transfer. A trip keeps a read lease on its original version until stopped. Serialize activation and deletion against lease acquisition.
4. If interrupted before commit, leave the old selection intact. On startup inspect unreferenced directories as untrusted staging. Reverify or remove them. If committed files fail to reopen, switch to a previously verified installed version in one transaction, quarantine the broken version and preserve the maximum accepted sequence. No fallback means unavailable. Never accept a fresh downgraded archive as recovery.
5. For explicit removal wait for readers, remove pointer and metadata, then reclaim unreferenced files. Retry cleanup after a crash. When no pointer remains, require a current trusted sequence from the bundled catalog or publisher before reinstall. Never let local deletion silently weaken downgrade checks.

## Trips and retention

- Begin in memory. Capture the current consent generation and eligibility. Turning history on mid-trip affects the next trip. On stop release sensors regardless of storage failure. Persist immediately only if both start and end are eligible. Bind a random session ID once and reject duplicates. Never retry a save after process death or change the original expiry on a retry.
- Deletion, disabling history and policy invalidation increment the generation and clear existing summaries atomically. Re-enabling cannot authorize an older queued write. A stricter reset on policy change is a proposed privacy rule requiring approval.
- Suppress expired rows before display. Purge on open, before reads and on a best-effort periodic job. A powered-off phone cannot guarantee physical erasure at the exact deadline. Handle clock rollback conservatively by suppressing suspect history pending review. Delete is logical. SQLite journals and flash storage preclude a secure overwrite promise.
- Keep sensor buffers bounded and volatile. Invalidate alignment on motion, reboot or mount loss. Separate encrypted research files require explicit consent, named access, expiry at intake and deliberate export. Delete on withdrawal or deadline, including researcher copies under the approved protocol. Refuse recording if expiry or key protection is unavailable.
- Replace bundled models through reviewed app releases. Roll back to validated baseline on failure. Keep redacted experiment metadata separate from private samples and model checkpoints.

See [security](../security/DATA_SECURITY.md) and [offline behavior](../architecture/OFFLINE_SYNC_ARCHITECTURE.md).

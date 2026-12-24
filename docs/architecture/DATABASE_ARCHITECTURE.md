# AeroNavis | Persistence decision

24 December 2026 · Recommendation for review · No production database or service exists.

## Decision

Use one app-private **Room database backed by SQLite** for region metadata, resumable transfers, opt-in summaries and a single privacy preference row. Store the preference with the summaries so revocation and deletion can commit together. Introduce DataStore only if independent settings grow enough to justify another store. No duplicate preference source.

No cloud database, account, authentication SDK, API service or sync worker in the car MVP. Signed static archives over HTTPS and offline imports are sufficient. A server outage must have no effect on an installed region. Do not attach an account to a download. Public keys for signature verification may ship in the app. Signing credentials stay with the pack publisher.

For an approved future account feature, the preferred single extension is **Android Credential Manager with Sign in with Google → FastAPI → PostgreSQL**. This follows the existing future service direction. Verify identity on the server and authorize each resource separately. Use PostgreSQL through a bounded TLS connection pool with a non-owner runtime role and separate migration role. Start with one region, unique identity constraints and owner-scoped indexes. Add pooling capacity, read replicas or partitioning only after measuring contention. No hosting provider or paid plan selected.

There is no Workers, R2, D1, Supabase, Neon or Firebase configuration in the repository. Avoid paying for multiple control planes. If substantial immutable file distribution is later needed, evaluate one static origin such as [R2](https://developers.cloudflare.com/r2/pricing/) for request volume, storage, ingress and distribution terms. It has no role in storing trip traces. Existing compatible LiteRT models ship with the app. FR-014 is a separate future decision.

## Storage comparison

Free allowances below are public plan snapshots, not capacity guarantees. Recheck region, support, billing, overages, quotas, retention and backup fees before activation. No account was created or charged.

| Option | Android and offline behavior | API, scale and security | Operating model and cost | Decision |
|---|---|---|---|---|
| [Room](https://developer.android.com/training/data-storage/room) | Kotlin/Android relational store with checked DAO queries and migrations. Fully local. | SQLite transactions and indexes. App sandbox. No built-in cloud sync. | Open source Jetpack, no service fee. Includes schema generation and migration testing work. | Select for API 29 floor, verify the chosen stable version under #8. |
| [Platform SQLite](https://developer.android.com/training/data-storage/sqlite) | Native offline SQL, no ORM. | Same device limits. Manual query mapping, transaction and version handling. | No service fee. More review surface for three maintainers. | Use for portable contract checks, keep Android access behind Room. |
| [DataStore](https://developer.android.com/topic/libraries/architecture/datastore) | Local asynchronous preferences or serialized objects. | No relational joins, cross-store atomicity or FK enforcement. | Open source Jetpack with no hosting. Separate migration and recovery logic. | Reconsider for independent UI settings only. |
| [D1](https://developers.cloudflare.com/d1/platform/pricing/) | SQLite semantics through a Workers API. Device needs its own offline store. | Bindings stay in Worker. App authorization and sync are custom. [Limits](https://developers.cloudflare.com/d1/platform/limits/) include 500 MB per free database and 10 GB paid. | Free 5M rows read and 100k written daily, 5 GB total. Scan cost, Worker runtime and platform coupling matter. | No Worker exists. PostgreSQL through [Hyperdrive](https://developers.cloudflare.com/hyperdrive/) is another option if Workers becomes standard. |
| [PostgreSQL](https://www.postgresql.org/about/licence/) | Server SQL via API. No client credentials or offline cache. | Constraints, transactions and [row security](https://www.postgresql.org/docs/current/ddl-rowsecurity.html). Explicit sync protocol. Table owners can bypass ordinary policies. | Open license, no license fee. Budget compute, storage, patches, TLS and restore drills. | Conditional preference for portable account data behind FastAPI. |
| [Supabase Postgres](https://supabase.com/pricing) | SQL via backend or managed APIs. Android offline merge remains application work. | Policy and pooling configuration. Never expose elevated keys. | Free plan lists 500 MB DB, two active projects and inactivity pauses. Managed platform dependencies. | Hosting alternative if operational needs warrant it. Extra Auth surface unnecessary here. |
| [Neon](https://neon.com/pricing) | Managed Postgres via pooled API connections. No Android offline replica. | Standard SQL roles and policies. Test cold wakeups and connection churn. | Free plan lists 100 CU-hours and 1 GB storage per project. Managed compute and recovery limits. | Possible future host. No present database workload. |
| [Cloud Firestore](https://firebase.google.com/docs/firestore/pricing) | Document store with Android SDK and [offline cache](https://firebase.google.com/docs/firestore/manage-data/enable-offline). Same-document changes use last write wins. | Security Rules and server IAM. Indexed document access scales but relational invariants need redesign. | Free 1 GiB, 50k reads, 20k writes and 20k deletes per day on one eligible database. Metered reads and vendor coupling. | No requirement for a managed replica. Do not replicate private navigation data. |

## Boundaries

Follow [Android offline-first guidance](https://developer.android.com/topic/architecture/data-layer/offline-first). Observe durable data through repositories. Perform file work and database I/O off the UI and estimator threads. Acquire a verified snapshot before a trip. Keep the estimator, inference and location processing on their own bounded paths. Read a prebuilt local place index directly from its pack. No database lookup for each IMU event.

See [data placement](../database/DATABASE_DESIGN.md), [schema](../database/DATABASE_SCHEMA.md), [sync](OFFLINE_SYNC_ARCHITECTURE.md), [identity](../authentication/GOOGLE_AUTHENTICATION.md) and [audit and delivery](../development/REPOSITORY_AUDIT.md).

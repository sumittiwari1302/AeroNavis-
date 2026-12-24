# Entity relationships

```mermaid
erDiagram
    REGION_VERSION ||--o| ACTIVE_REGION : "selected by composite foreign key"
    REGION_VERSION {
        string region_id PK
        string version PK
        int release_seq
    }
    ACTIVE_REGION {
        string region_id PK,FK
        string version FK
        int max_release_seq
    }
    TRANSFER {
        string transfer_id PK
        string region_id
        string version
    }
    PRIVACY_PREFERENCES {
        int singleton PK
        int generation
    }
    NAVIGATION_SESSION {
        string session_id PK
        int consent_generation
        int expires_at_ms
    }
```

Release sequence uniqueness is scoped to the region. A version can exist without being active. Transfers reference a proposed key before a version exists. The consent comparison is a transactional write guard, not a foreign key. An expired or deleted summary must not remove a map or vice versa.

## Optional account boundary

```mermaid
erDiagram
    ACCOUNT ||--o{ APP_SESSION : authorizes
    ACCOUNT {
        uuid id PK
        string issuer
        string subject
    }
    APP_SESSION {
        uuid id PK
        uuid account_id FK
        string token_digest UK
    }
```

The second diagram is conditional. There is no cross-device join to local trip data. See [identity design](../authentication/GOOGLE_AUTHENTICATION.md).

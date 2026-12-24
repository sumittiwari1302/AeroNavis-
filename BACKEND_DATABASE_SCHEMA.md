# Backend Architecture & Database Schema — AeroNavis

**Version:** 1.0  
**Status:** Approved for Engineering Planning  

---

## 1. Backend Necessity Evaluation

AeroNavis is **offline-first**. Real-time sensor fusion, AI inference, map rendering, and routing **must remain 100% on-device**.

- **MVP Decision**: **No backend server or cloud database is required for the MVP.**
  - Models (`model_int8.tflite`) are bundled in the APK `assets/` directory.
  - Offline map packs and `.osm.pbf` extracts are downloaded directly from public/CDN mirrors.
  - Navigation session history is stored locally on-device using **Android Room (SQLite)**.

## 2. Optional Future Backend (Post-MVP)

A minimal **FastAPI + PostgreSQL** backend is justified *only* in Post-MVP for:
1. **OTA LiteRT Model Distribution**: Serving versioned `.tflite` model manifests and checksums.
2. **Opt-In Anonymized Telemetry**: Aggregating coarse outage statistics and crash/thermal reports (never continuous raw IMU/GNSS streams).

### Optional Backend Architecture

```mermaid
flowchart LR
    App["AeroNavis Android App"] -->|"GET /v1/models/latest"| API["FastAPI Service"]
    App -->|"POST /v1/telemetry (Opt-in)"| API
    API --> PG["PostgreSQL"]
    API --> S3["Object Storage (S3/R2 for .tflite)"]
```

## 3. API Endpoint Specifications (Post-MVP)

| Method | Endpoint | Purpose | Auth |
| :--- | :--- | :--- | :--- |
| `GET` | `/v1/models/latest?vehicle=car` | Returns latest compatible LiteRT model version, SHA-256, and download URL. | Public / API Key |
| `POST` | `/v1/telemetry/session` | Submits anonymized session summary (outage duration, device model, thermal state). | Anonymous Token |

## 4. Database Schema

### 4.1 Local On-Device Database (MVP — Android Room / SQLite)

Used to store navigation session summaries and offline map pack metadata locally.

```mermaid
erDiagram
    NAVIGATION_SESSION {
        string session_id PK
        string vehicle_mode
        long start_time_ms
        long end_time_ms
        float total_distance_m
        long outage_duration_ms
        float max_uncertainty_m
    }
    OFFLINE_REGION {
        string region_id PK
        string name
        string bbox_json
        long size_bytes
        long downloaded_at_ms
    }
```

### 4.2 Future Server Database (Post-MVP — PostgreSQL)

Only deployed if OTA model management and opt-in telemetry are enabled.

- **`model_releases`**: `id (UUID PK)`, `vehicle_mode (VARCHAR)`, `version (VARCHAR)`, `sha256 (CHAR(64))`, `file_url (TEXT)`, `min_app_version (INT)`, `created_at (TIMESTAMPTZ)`.
- **`anonymized_telemetry`**: `id (UUID PK)`, `device_model (VARCHAR)`, `android_api (INT)`, `vehicle_mode (VARCHAR)`, `outage_duration_ms (BIGINT)`, `avg_confidence (FLOAT)`, `thermal_throttled (BOOLEAN)`, `created_at (TIMESTAMPTZ)`.

**Privacy Rule**: No user accounts, no emails, no device IMEI, and no raw GPS/IMU trajectories are stored on the backend.

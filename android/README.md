# Android Application (`android/`)

Offline-first Android car navigation app (Kotlin, Jetpack Compose, Material 3, Room, MapLibre Native, proposed min API 29).

## Module Layout

- `app/` — Application entry point, DI wiring, foreground location service, and app-level navigation
- `core/sensors/` — `SensorManager`, `LocationManager`, timestamp ordering, and capability reporting (`@sumittiwari1302`)
- `core/fusion/` — 15-DOF error-state EKF, alignment, Mahalanobis gating, and car constraints (`@sumittiwari1302`)
- `core/navigation/` — Road candidate matching, outage/pause policy, and guidance state machine (`@sumittiwari1302`)
- `core/maps/` — MapLibre rendering, local search, and offline routing adapter (`@rudraabhishek-collab`)
- `core/storage/` — Room database, pack verification, and atomic snapshot activation (`@rudraabhishek-collab`)
- `core/ui/` — Shared Compose theme, WCAG 2.2 AA components, and uncertainty overlays (`@rudraabhishek-collab`)
- `feature/` — Feature screens (Home, Region Manager, Preview, Setup, Driving, Diagnostics, Summary) (`@rudraabhishek-collab`)

See [docs/TRD.md](../docs/TRD.md), [docs/SYSTEM_DESIGN.md](../docs/SYSTEM_DESIGN.md), [docs/UI_UX_DESIGN_BRIEF.md](../docs/UI_UX_DESIGN_BRIEF.md), and [docs/REPOSITORY_STRUCTURE.md](../docs/REPOSITORY_STRUCTURE.md).

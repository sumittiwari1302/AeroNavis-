# UI/UX Design Brief — AeroNavis

**Version:** 1.0  
**Status:** Approved for Engineering Planning  

---

## 1. Visual Direction

- **Theme**: Clean, modern, **light-themed** interface (white `#FFFFFF` and soft slate `#F8FAFC` surfaces) with high-contrast typography (`#0F172A`) and purposeful blue accents (`#2563EB`).
- **Avoid**: Dark-first UI, heavy gradients, decorative animations, or cluttered dashboards that distract drivers.
- **Honest Uncertainty**: Never display a sharp, confident GPS arrow when positioning is uncertain. Always render a translucent **Uncertainty Circle** proportional to the ES-EKF 95% confidence radius ($r_{95}$).

## 2. Color Palette & Typography

| Token | HEX | Usage |
| :--- | :--- | :--- |
| `BackgroundPrimary` | `#FFFFFF` | Cards, bottom sheets, dialogs |
| `SurfaceSecondary` | `#F8FAFC` | Dashboard backgrounds |
| `TextPrimary` | `#0F172A` | Primary headings, speed, distance |
| `AccentBlue` | `#2563EB` | Active route, primary CTAs |
| `StatusGood` | `#16A34A` | GNSS `GOOD`, healthy sensors |
| `StatusDegraded` | `#D97706` | GNSS `DEGRADED`, AI Dead Reckoning active |
| `StatusOutage` | `#DC2626` | GNSS `OUTAGE`, high uncertainty |

- **Typography**: `Inter` or system `Roboto` with tabular numerals (`fontFeatureSettings = "tnum"`) for speed, $C/N_0$, and distance metrics.

## 3. Required Screens Specification

| # | Screen | Purpose & Main Components | Key States |
| :--- | :--- | :--- | :--- |
| 1 | **Splash & Onboarding** | Explains offline-first AI navigation; 3-slide swipeable intro. | Loading / Ready |
| 2 | **Permission & Capability** | Explains Location + Sensor permissions; shows GNSS, NavIC, IMU, Barometer checkmarks. | Granted / Denied / Unsupported |
| 3 | **Vehicle & Calibration** | Car Mode selector (Two-Wheeler marked *Coming Soon*); 5-second stationary calibration progress ring. | Idle / Calibrating / Motion Detected Error |
| 4 | **Home & Map Screen** | Full-screen MapLibre Compose view, search/destination bar, offline status pill, "Start Navigation" CTA. | Offline Ready / No Map Downloaded |
| 5 | **Active Navigation** | Turn-by-turn banner, route line, vehicle puck + **Uncertainty Circle**, GNSS/AI mode badge. | GNSS Good / AI Dead Reckoning / Thermal Saver |
| 6 | **GNSS & Sensor Health** | Bottom sheet/screen showing live IMU Hz, Satellite count, NavIC count, avg $C/N_0$, ES-EKF covariance. | Live Streaming / Sensor Stalled |
| 7 | **Offline Map Manager** | List of regional `.mbtiles` + `.osm.pbf` packs with download progress and storage size. | Downloading / Stored / Storage Full |
| 8 | **Session Summary & Settings** | Post-drive summary (distance, outage duration, max uncertainty); unit & debug-log settings. | Saved / Empty |

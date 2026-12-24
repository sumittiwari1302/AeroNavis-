# Pose, Measurement & Guidance Contracts

**Schema Version:** `1.0.0`  
**Issue:** `#4` (`[04/70 P0] Specify pose, measurement and guidance contracts`)  
**Requirements:** `FR-007`, `AN-004`, `M0`  
**Scope:** Car MVP only (no forced road snapping, lane claims, or unvalidated outage extension).

---

## 1. Nominal Pose & 15-Dimensional Error State

### 1.1 Nominal Pose Contract
- **Position Origin**: Local ENU tangent-plane anchor `(lat0, lon0, alt0)` in WGS84.
- **Quaternion Convention**: Hamilton `[w, x, y, z]`, representing rotation from **Vehicle Body (`VEHICLE_FLU`) to Local ENU (`LOCAL_ENU`)**.
- **Horizontal Covariance Units**: `m^2` ($2 \times 2$ East-North submatrix $\mathbf{P}_{EN}$).

| Field | Type | Units | Description |
| :--- | :--- | :--- | :--- |
| `schema_version` | `string` | SemVer | `"1.0.0"` |
| `timestamp_ns` | `int64` | `elapsedRealtimeNanos` | Filter state time. |
| `enu_origin` | `float64[3]` | `[deg, deg, m]` | `[lat0, lon0, alt0]` anchor. |
| `position_enu` | `float64[3]` | `m` | `[E, N, U]` |
| `velocity_enu` | `float64[3]` | `m/s` | `[vE, vN, vU]` |
| `quaternion_wxyz` | `float64[4]` | unitless | `[w, x, y, z]` (`VEHICLE_FLU` → `LOCAL_ENU`). |
| `horiz_cov_en` | `float64[4]` | `m^2` | Row-major `[P_EE, P_EN, P_NE, P_NN]`. |
| `yaw_resolved` | `bool` | — | `false` disables Car NHC updates. |
| `fix_state` | `enum` | — | `GNSS_GOOD`, `GNSS_DEGRADED`, `INERTIAL_BOUNDED`, `UNAVAILABLE`. |
| `source_flags` | `string[]` | — | e.g. `["IMU", "GNSS"]` or `["IMU", "TCN"]`. |

### 1.2 15-Dimensional Error-State Ordering ($\delta\mathbf{x}$)
| Indices | Symbol | Dimension | Units | Description |
| :--- | :--- | :--- | :--- | :--- |
| `0..2` | $\delta\mathbf{p}$ | 3 | `m` | Position error in `LOCAL_ENU` |
| `3..5` | $\delta\mathbf{v}$ | 3 | `m/s` | Velocity error in `LOCAL_ENU` |
| `6..8` | $\delta\boldsymbol{\theta}$ | 3 | `rad` | Attitude error (right-perturbation in `VEHICLE_FLU`) |
| `9..11` | $\delta\mathbf{b}_a$ | 3 | `m/s^2` | Accelerometer bias error |
| `12..14` | $\delta\mathbf{b}_g$ | 3 | `rad/s` | Gyroscope bias error |

---

## 2. Measurement Envelope

Missing dimensions **MUST** remain absent (`null`); never fabricate speed or heading.

| Field | Type | Description |
| :--- | :--- | :--- |
| `observation_time_ns` | `int64` | Monotonic `elapsedRealtimeNanos` of measurement. |
| `available_axes` | `string[]` | Observed dimensions, e.g. `["pos_e", "pos_n"]` (position-only). |
| `values` | `map<string, float64>` | Only keys listed in `available_axes`. |
| `uncertainty` | `map<string, float64>` | 1-sigma SI uncertainty per available axis. |
| `quality` | `enum` | `GOOD`, `DEGRADED`, `UNAVAILABLE`. |
| `rejection_reason` | `string?` | `null` if accepted; else `STALE_FIX`, `MAHALANOBIS_GATE`, `UNRESOLVED_YAW`. |

---

## 3. Fix States vs. Guidance States

Fix state and guidance state are **strictly separate**. Unknown position must never authorize an exact maneuver.

| `fix_state` | Meaning | Legal `guidance_state` | UI Behavior |
| :--- | :--- | :--- | :--- |
| `GNSS_GOOD` | Valid GNSS + ES-EKF converged | `ACTIVE` (or `PAUSED` on fork ambiguity) | Normal turn-by-turn |
| `GNSS_DEGRADED` | High HDOP / multipath | `CAUTION` or `PAUSED` | Show uncertainty circle |
| `INERTIAL_BOUNDED` | Outage dead-reckoning within $r_{95}$ bound | `CAUTION` or `PAUSED` | Expanding uncertainty circle |
| `UNAVAILABLE` | Uninitialized or diverged | `PAUSED` | Pause maneuver; show `last_reliable_time_ns` |

---

## 4. Test & Invalid-Input Fixtures

### 4.1 Position-Only Update (No Fabricated Speed)
```json
{
  "observation_time_ns": 5000000000,
  "available_axes": ["pos_e", "pos_n"],
  "values": { "pos_e": 120.4, "pos_n": -45.2 },
  "uncertainty": { "pos_e": 3.0, "pos_n": 3.0 },
  "quality": "GOOD",
  "rejection_reason": null
}
```
*Expected*: Filter updates $\mathbf{p}_{E,N}$ only; velocity $\mathbf{v}$ is not fabricated.

### 4.2 Unresolved Yaw (Disables Car NHC)
- Input: `yaw_resolved: false`.
- *Expected*: Car Non-Holonomic Constraints ($v_y = 0, v_z = 0$) are **disabled** until yaw converges.

### 4.3 Fresh-but-Inconsistent Fix (Stale / Gate Rejection)
- Input: GNSS fix with `observation_time_ns` 4.5s behind filter time → `rejection_reason: "STALE_FIX"`.
- *Expected*: Measurement rejected; `fix_state` remains `INERTIAL_BOUNDED`.

### 4.4 Paused Fork with Recent Fix
- Input: `fix_state: "GNSS_GOOD"`, `horiz_cov_en` $r_{95} = 18\text{ m}$ near two conflicting highway exits separated by $12\text{ m}$.
- *Expected*: `guidance_state: "PAUSED"`, `last_reliable_time_ns: 4800000000` (no forced road snapping).

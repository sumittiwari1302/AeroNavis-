# Sensor Timestamps & Coordinate Conventions Contract

**Schema Version:** `1.0.0`  
**Issue:** `#1` (`[01/70 P0] Define sensor timestamps and coordinate conventions`)  
**Requirements:** `FR-001`, `AN-001`, `M0`  
**Scope:** Car MVP only (no motorcycle calibration, mandatory NavIC, or camera tracking).

---

## 1. Versioned Field Table

All sensor, GNSS, and replay records MUST conform to `schema_version: "1.0.0"`.

| Field | Type | Nullable | Units / Format | Description |
| :--- | :--- | :--- | :--- | :--- |
| `schema_version` | `string` | No | SemVer (`"1.0.0"`) | Contract version. Unsupported versions MUST be rejected. |
| `source` | `string` | No | Enum (`ACCEL`, `GYRO`, `GNSS`, `BARO`) | Sensor or positioning subsystem origin. |
| `boot_epoch` | `string` | No | UUIDv4 | Unique ID generated per device boot. Mixed epochs in one stream MUST be rejected. |
| `sequence` | `int64` | No | Monotonic counter | Per-source 0-indexed sequence number for gap/drop detection. |
| `measurement_time_ns` | `int64` | No | Nanoseconds (`elapsedRealtimeNanos`) | **Primary integration timestamp.** Monotonic time since boot when hardware sampled the event. |
| `arrival_time_ns` | `int64` | No | Nanoseconds (`elapsedRealtimeNanos`) | Monotonic time when the Android callback delivered the event. Used for latency monitoring only. |
| `utc_display_time_ms` | `int64` | Yes | Unix epoch ms | **Display/logging only.** Never used for integration or fusion. |
| `units` | `string` | No | SI (`m/s^2`, `rad/s`, `deg`, `hPa`) | Explicit unit tag. Unknown units MUST be rejected. |
| `frame` | `string` | No | Enum (`PHONE`, `VEHICLE_FLU`, `LOCAL_ENU`, `WGS84`) | Coordinate frame of the payload vector. |
| `quality` | `string` | No | Enum (`GOOD`, `DEGRADED`, `UNAVAILABLE`) | Explicit signal/measurement quality flag. |
| `accuracy` | `float64` | Yes | SI (`m`, `m/s^2`, `rad/s`) | Estimated 1-sigma accuracy/uncertainty, or `null` if unavailable. |

---

## 2. Timebase & Integration Rule

- **Monotonic vs. UTC**: `measurement_time_ns` and `arrival_time_ns` use `SystemClock.elapsedRealtimeNanos()` (strictly monotonic, includes deep sleep). `utc_display_time_ms` is strictly for UI/log display.
- **Integration Time**: An event measured at `1.000 s` (`1_000_000_000 ns`) and delivered at `1.080 s` (`1_080_000_000 ns`) **MUST** use `1.000 s` (`measurement_time_ns`) for ES-EKF integration.
- **Reboot Handling**: A device reboot resets `elapsedRealtimeNanos()` and **MUST** generate a new `boot_epoch` UUID.

---

## 3. Coordinate Frames & Axis Conventions

All frames are **right-handed**. Positive rotation follows the **right-hand rule** (thumb along positive axis, fingers curl in positive rotation direction).

```text
   PHONE FRAME (P)                 VEHICLE FRAME (V - FLU)           LOCAL FRAME (ENU)
        +Yp (Top)                        +Xv (Forward)                    +N (North / Y)
         |                                ^                                ^
         |                                |                                |
         o---> +Xp (Right)       +Yv <----o (Up: +Zv)                      o---> +E (East / X)
        /                      (Left)                                     /
      +Zp (Out of screen)                                               +U (Up / Z)
```

- **Phone Frame (`PHONE`)**: Standard Android sensor frame (`+Xp` right, `+Yp` top, `+Zp` out of screen).
- **Vehicle Frame (`VEHICLE_FLU`)**: Forward (`+Xv`), Left (`+Yv`), Up (`+Zv`).
- **Local Navigation Frame (`LOCAL_ENU`)**: East (`+E`), North (`+N`), Up (`+U`).
- **Units**: Acceleration in `m/s²`, angular rate in `rad/s`.
- **Gravity Convention**:
  - **Raw Accelerometer (`Sensor.TYPE_ACCELEROMETER`)**: Measures specific force $\mathbf{f} = \mathbf{a} - \mathbf{g}$. Stationary flat phone reads $(0, 0, +9.80665)\text{ m/s}^2$. **Required for ES-EKF.**
  - **Gravity-Removed (`Sensor.TYPE_LINEAR_ACCELERATION`)**: OS-filtered; not used as primary ES-EKF input.

---

## 4. Synthetic Sample Records & Conversion Example

### 4.1 Sample Records (JSON)

```json
[
  {
    "schema_version": "1.0.0",
    "source": "ACCEL",
    "boot_epoch": "550e8400-e29b-41d4-a716-446655440000",
    "sequence": 100,
    "measurement_time_ns": 1000000000,
    "arrival_time_ns": 1080000000,
    "utc_display_time_ms": null,
    "units": "m/s^2",
    "frame": "PHONE",
    "quality": "GOOD",
    "accuracy": 0.05,
    "values": [0.0, 1.5, 9.80665]
  },
  {
    "schema_version": "1.0.0",
    "source": "GYRO",
    "boot_epoch": "550e8400-e29b-41d4-a716-446655440000",
    "sequence": 100,
    "measurement_time_ns": 1000000000,
    "arrival_time_ns": 1080000000,
    "utc_display_time_ms": null,
    "units": "rad/s",
    "frame": "PHONE",
    "quality": "GOOD",
    "accuracy": 0.002,
    "values": [0.0, 0.0, 0.12]
  },
  {
    "schema_version": "1.0.0",
    "source": "GNSS",
    "boot_epoch": "550e8400-e29b-41d4-a716-446655440000",
    "sequence": 10,
    "measurement_time_ns": 1000000000,
    "arrival_time_ns": 1045000000,
    "utc_display_time_ms": 1735028700000,
    "units": "deg",
    "frame": "WGS84",
    "quality": "GOOD",
    "accuracy": 3.5,
    "values": [28.6139, 77.2090, 216.0]
  }
]
```

### 4.2 Worked 90° Rotation Conversion Example

Suppose the phone is mounted flat (`+Yp` aligned with Vehicle Forward `+Xv`, `+Xp` aligned with Vehicle Right `-Yv`, `+Zp` aligned with `+Zv`). The phone-to-vehicle rotation matrix $\mathbf{R}_P^V$ is a $+90^\circ$ rotation around $Z$:

$$\mathbf{R}_P^V = \begin{bmatrix} 0 & 1 & 0 \\ -1 & 0 & 0 \\ 0 & 0 & 1 \end{bmatrix}$$

Applying $\mathbf{v}^V = \mathbf{R}_P^V \mathbf{v}^P$ to the sample `ACCEL` vector $[0.0, 1.5, 9.80665]^T$:

$$\mathbf{v}^V = \begin{bmatrix} 0 & 1 & 0 \\ -1 & 0 & 0 \\ 0 & 0 & 1 \end{bmatrix} \begin{bmatrix} 0.0 \\ 1.5 \\ 9.80665 \end{bmatrix} = \begin{bmatrix} 1.5 \\ 0.0 \\ 9.80665 \end{bmatrix}\text{ m/s}^2$$

This recovers $+1.5\text{ m/s}^2$ forward acceleration along $+X_v$ and $+9.80665\text{ m/s}^2$ upward specific force along $+Z_v$.

---

## 5. Schema Rejection Rules

1. **Unsupported `schema_version`**: Reject any record where `schema_version != "1.0.0"`.
2. **Mixed `boot_epoch`**: Reject or split any session stream containing more than one `boot_epoch` UUID.
3. **Unknown `units`**: Reject any record whose `units` is not in `{"m/s^2", "rad/s", "deg", "hPa"}`.

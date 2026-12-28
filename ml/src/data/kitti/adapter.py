"""KITTI Raw unsynchronized 100 Hz OXTS parser and causal window builder."""

from __future__ import annotations

import math
from dataclasses import dataclass
from datetime import datetime
from pathlib import Path
from typing import Sequence

import numpy as np


# Official KITTI OXTS data/*.txt 0-based column indices:
# 8: vf (forward velocity, m/s)
# 11: ax, 12: ay, 13: az (m/s^2, vehicle FLU)
# 17: wx, 18: wy, 19: wz (rad/s, vehicle FLU)
_VF_IDX = 8
_AX_IDX = 11
_AY_IDX = 12
_AZ_IDX = 13
_WX_IDX = 17
_WY_IDX = 18
_WZ_IDX = 19
_MIN_OXTS_COLS = 20


class KittiValidationError(ValueError):
    """Raised when a KITTI OXTS sequence fails schema or 100 Hz checks."""


@dataclass(frozen=True)
class KittiOxtsSample:
    """Single 100 Hz OXTS measurement in AeroNavis vehicle FLU frame."""

    timestamp_s: float
    accel_x_mps2: float
    accel_y_mps2: float
    accel_z_mps2: float
    gyro_x_rads: float
    gyro_y_rads: float
    gyro_z_rads: float
    vf_mps: float


@dataclass(frozen=True)
class KittiSequenceReport:
    """Quality and sampling-rate report for a loaded KITTI OXTS sequence."""

    sequence_name: str
    sample_count: int
    estimated_hz: float
    samples: tuple[KittiOxtsSample, ...]


def _parse_kitti_timestamp(raw: str) -> float:
    text = raw.strip()
    # KITTI timestamps: YYYY-MM-DD HH:MM:SS.fffffffff -> truncate to microseconds
    if "." in text:
        head, frac = text.split(".", 1)
        text = f"{head}.{frac[:6].ljust(6, '0')}"
    return datetime.fromisoformat(text).timestamp()


def load_kitti_oxts_sequence(oxts_dir: Path) -> KittiSequenceReport:
    """Load and validate an unsynchronized 100 Hz KITTI `oxts/` directory."""
    ts_file = oxts_dir / "timestamps.txt"
    data_dir = oxts_dir / "data"
    if not ts_file.exists() or not data_dir.is_dir():
        raise KittiValidationError(f"Missing timestamps.txt or data/ in {oxts_dir}")

    raw_ts = [line for line in ts_file.read_text(encoding="utf-8").splitlines() if line.strip()]
    data_files = sorted(data_dir.glob("*.txt"))
    if len(raw_ts) != len(data_files) or len(raw_ts) < 2:
        raise KittiValidationError(
            f"Timestamp/data count mismatch ({len(raw_ts)} vs {len(data_files)}) in {oxts_dir}"
        )

    samples: list[KittiOxtsSample] = []
    prev_t: float | None = None
    for ts_line, df in zip(raw_ts, data_files):
        t_s = _parse_kitti_timestamp(ts_line)
        if prev_t is not None and t_s <= prev_t:
            raise KittiValidationError(f"Non-monotonic timestamp in {oxts_dir}: {t_s} <= {prev_t}")
        prev_t = t_s

        parts = df.read_text(encoding="utf-8").strip().split()
        if len(parts) < _MIN_OXTS_COLS:
            raise KittiValidationError(f"Expected >= {_MIN_OXTS_COLS} cols in {df.name}")
        vals = [float(parts[i]) for i in (_AX_IDX, _AY_IDX, _AZ_IDX, _WX_IDX, _WY_IDX, _WZ_IDX, _VF_IDX)]
        if not all(math.isfinite(v) for v in vals):
            raise KittiValidationError(f"Non-finite OXTS value in {df.name}")

        samples.append(
            KittiOxtsSample(
                timestamp_s=t_s,
                accel_x_mps2=vals[0],
                accel_y_mps2=vals[1],
                accel_z_mps2=vals[2],
                gyro_x_rads=vals[3],
                gyro_y_rads=vals[4],
                gyro_z_rads=vals[5],
                vf_mps=vals[6],
            )
        )

    deltas = [samples[i].timestamp_s - samples[i - 1].timestamp_s for i in range(1, len(samples))]
    estimated_hz = 1.0 / (sum(deltas) / len(deltas))
    if abs(estimated_hz - 100.0) > 5.0:
        raise KittiValidationError(
            f"Sequence {oxts_dir.name} is {estimated_hz:.2f} Hz, not genuine 100 Hz"
        )

    return KittiSequenceReport(
        sequence_name=oxts_dir.parent.name,
        sample_count=len(samples),
        estimated_hz=round(estimated_hz, 2),
        samples=tuple(samples),
    )


def build_causal_windows(
    samples: Sequence[KittiOxtsSample],
    window_size: int = 200,
    stride: int = 20,
) -> tuple[np.ndarray, np.ndarray]:
    """Build causal [N, 200, 6] IMU windows and [N, 1] delta_v_forward_mps labels."""
    if len(samples) < window_size:
        return np.empty((0, window_size, 6), dtype=np.float32), np.empty((0, 1), dtype=np.float32)

    xs: list[list[list[float]]] = []
    ys: list[list[float]] = []
    for start in range(0, len(samples) - window_size + 1, stride):
        win = samples[start : start + window_size]
        xs.append(
            [
                [
                    s.accel_x_mps2,
                    s.accel_y_mps2,
                    s.accel_z_mps2,
                    s.gyro_x_rads,
                    s.gyro_y_rads,
                    s.gyro_z_rads,
                ]
                for s in win
            ]
        )
        ys.append([win[-1].vf_mps - win[0].vf_mps])

    return np.asarray(xs, dtype=np.float32), np.asarray(ys, dtype=np.float32)

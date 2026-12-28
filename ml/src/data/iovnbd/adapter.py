"""IO-VNBD CSV ingestion, schema validation, and AeroNavis contract checks."""

from __future__ import annotations

import csv
import math
from dataclasses import dataclass
from pathlib import Path
from typing import Iterable


REQUIRED_SMARTPHONE_COLUMNS = (
    "timestamp",
    "accel_x",
    "accel_y",
    "accel_z",
    "gyro_x",
    "gyro_y",
    "gyro_z",
)


class IOVNBDValidationError(ValueError):
    """Raised when an IO-VNBD recording fails schema or integrity checks."""


@dataclass(frozen=True)
class IOVNBDDriveReport:
    """Per-drive quality and compatibility summary for an IO-VNBD recording."""

    file_name: str
    row_count: int
    duplicate_timestamps: int
    non_finite_values: int
    estimated_hz: float
    compatible_with_100hz_tcn: bool


def inspect_iovnbd_csv(
    csv_path: Path,
    required_columns: Iterable[str] = REQUIRED_SMARTPHONE_COLUMNS,
) -> IOVNBDDriveReport:
    """Validate an IO-VNBD CSV file and compute per-drive quality metrics.

    Args:
        csv_path: Path to the IO-VNBD CSV file.
        required_columns: Columns required for smartphone IMU ingestion.

    Returns:
        IOVNBDDriveReport with row counts, integrity counts, and 100 Hz compatibility.

    Raises:
        IOVNBDValidationError: If required columns are missing or file has < 2 rows.
    """
    if not csv_path.exists():
        raise IOVNBDValidationError(f"Missing IO-VNBD file: {csv_path}")

    with csv_path.open("r", encoding="utf-8", newline="") as handle:
        reader = csv.DictReader(handle)
        fieldnames = tuple(reader.fieldnames or ())
        missing = [col for col in required_columns if col not in fieldnames]
        if missing:
            raise IOVNBDValidationError(
                f"Missing required columns in {csv_path.name}: {missing}"
            )

        timestamps: list[float] = []
        non_finite = 0
        for row in reader:
            ts = float(row["timestamp"])
            if not math.isfinite(ts):
                non_finite += 1
            timestamps.append(ts)
            for col in required_columns:
                if col == "timestamp":
                    continue
                val = float(row[col])
                if not math.isfinite(val):
                    non_finite += 1

    if len(timestamps) < 2:
        raise IOVNBDValidationError(
            f"Insufficient rows ({len(timestamps)}) in {csv_path.name}"
        )

    duplicates = len(timestamps) - len(set(timestamps))
    deltas = [
        timestamps[i] - timestamps[i - 1]
        for i in range(1, len(timestamps))
        if timestamps[i] > timestamps[i - 1]
    ]
    mean_dt = sum(deltas) / len(deltas) if deltas else 0.0
    estimated_hz = (1.0 / mean_dt) if mean_dt > 0.0 else 0.0

    # AeroNavis tcn_speed_change_v1 requires 100 Hz (normalized_vehicle_flu_100hz).
    compatible_100hz = abs(estimated_hz - 100.0) <= 5.0

    return IOVNBDDriveReport(
        file_name=csv_path.name,
        row_count=len(timestamps),
        duplicate_timestamps=duplicates,
        non_finite_values=non_finite,
        estimated_hz=round(estimated_hz, 2),
        compatible_with_100hz_tcn=compatible_100hz,
    )

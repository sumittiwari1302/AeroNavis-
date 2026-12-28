"""Validation for monotonic 100 Hz Android pilot recordings."""

from __future__ import annotations

from typing import Sequence


class PilotValidationError(ValueError):
    """Raised when a physical pilot recording fails 100 Hz or monotonicity checks."""


def validate_pilot_imu_timestamps_ns(timestamps_ns: Sequence[int]) -> float:
    """Verify monotonic nanosecond timestamps and genuine ~100 Hz delivery."""
    if len(timestamps_ns) < 200:
        raise PilotValidationError(f"Insufficient pilot samples: {len(timestamps_ns)} < 200")
    deltas_ns: list[int] = []
    for i in range(1, len(timestamps_ns)):
        dt = timestamps_ns[i] - timestamps_ns[i - 1]
        if dt <= 0:
            raise PilotValidationError(f"Non-monotonic timestamp at index {i}")
        deltas_ns.append(dt)
    mean_hz = 1_000_000_000.0 / (sum(deltas_ns) / len(deltas_ns))
    if abs(mean_hz - 100.0) > 10.0:
        raise PilotValidationError(f"Pilot IMU rate {mean_hz:.2f} Hz is outside 100 +/- 10 Hz")
    return round(mean_hz, 2)

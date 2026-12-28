"""Unit tests for the IO-VNBD dataset adapter."""

from __future__ import annotations

import tempfile
import unittest
from pathlib import Path

from ml.src.data.iovnbd.adapter import (
    IOVNBDValidationError,
    inspect_iovnbd_csv,
)


class IOVNBDAdapterTests(unittest.TestCase):
    def test_valid_10hz_csv_flags_100hz_incompatibility(self) -> None:
        with tempfile.TemporaryDirectory() as tmp:
            csv_path = Path(tmp) / "drive_10hz.csv"
            csv_path.write_text(
                "timestamp,accel_x,accel_y,accel_z,gyro_x,gyro_y,gyro_z\n"
                "0.0,0.1,0.0,9.81,0.0,0.0,0.0\n"
                "0.1,0.2,0.0,9.81,0.0,0.0,0.01\n"
                "0.2,0.1,0.0,9.81,0.0,0.0,0.02\n",
                encoding="utf-8",
            )
            report = inspect_iovnbd_csv(csv_path)
            self.assertEqual(report.row_count, 3)
            self.assertEqual(report.duplicate_timestamps, 0)
            self.assertEqual(report.non_finite_values, 0)
            self.assertAlmostEqual(report.estimated_hz, 10.0, places=1)
            self.assertFalse(report.compatible_with_100hz_tcn)

    def test_missing_columns_raises_validation_error(self) -> None:
        with tempfile.TemporaryDirectory() as tmp:
            csv_path = Path(tmp) / "bad.csv"
            csv_path.write_text("timestamp,accel_x\n0.0,0.1\n0.1,0.2\n", encoding="utf-8")
            with self.assertRaises(IOVNBDValidationError):
                inspect_iovnbd_csv(csv_path)


if __name__ == "__main__":
    unittest.main()

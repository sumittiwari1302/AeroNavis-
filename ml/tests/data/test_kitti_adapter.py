"""Unit tests for the KITTI Raw 100 Hz OXTS adapter."""

from __future__ import annotations

import tempfile
import unittest
from pathlib import Path

from ml.src.data.kitti.adapter import (
    KittiValidationError,
    build_causal_windows,
    load_kitti_oxts_sequence,
)


def _write_oxts_fixture(root: Path, count: int, step_ns: int) -> Path:
    oxts = root / "seq_00" / "oxts"
    data_dir = oxts / "data"
    data_dir.mkdir(parents=True)
    ts_lines: list[str] = []
    for i in range(count):
        total_ns = i * step_ns
        sec = total_ns // 1_000_000_000
        rem_ns = total_ns % 1_000_000_000
        ts_lines.append(f"2011-09-26 13:00:{sec:02d}.{rem_ns:09d}")
        cols = ["0.0"] * 30
        cols[8] = f"{10.0 + 0.01 * i:.4f}"  # vf
        cols[11] = "0.5"  # ax
        cols[13] = "9.81"  # az
        (data_dir / f"{i:010d}.txt").write_text(" ".join(cols) + "\n", encoding="utf-8")
    (oxts / "timestamps.txt").write_text("\n".join(ts_lines) + "\n", encoding="utf-8")
    return oxts


class KittiAdapterTests(unittest.TestCase):
    def test_loads_100hz_oxts_and_builds_200x6_causal_windows(self) -> None:
        with tempfile.TemporaryDirectory() as tmp:
            oxts = _write_oxts_fixture(Path(tmp), count=220, step_ns=10_000_000)
            report = load_kitti_oxts_sequence(oxts)
            self.assertEqual(report.sample_count, 220)
            self.assertAlmostEqual(report.estimated_hz, 100.0, places=1)
            x, y = build_causal_windows(report.samples, window_size=200, stride=20)
            self.assertEqual(x.shape, (2, 200, 6))
            self.assertEqual(y.shape, (2, 1))
            self.assertAlmostEqual(float(y[0, 0]), 1.99, places=2)

    def test_rejects_10hz_synced_oxts_sequence(self) -> None:
        with tempfile.TemporaryDirectory() as tmp:
            oxts = _write_oxts_fixture(Path(tmp), count=20, step_ns=100_000_000)
            with self.assertRaises(KittiValidationError):
                load_kitti_oxts_sequence(oxts)


if __name__ == "__main__":
    unittest.main()

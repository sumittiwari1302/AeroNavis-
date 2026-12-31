"""Unit tests for Issue #23 deterministic pack builder and signed manifest verifier."""

from __future__ import annotations

import hashlib
import json
import sqlite3
import sys
import tempfile
import unittest
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent))
from pack_builder import (
    INDIA_FORMAT,
    REQUIRED_ASSETS,
    ChecksumMismatchError,
    IncompatiblePackError,
    MissingAssetError,
    SignatureError,
    TestHmacSigner,
    build_deterministic_pack,
    smoke_test_offline_pack,
    verify_pack,
    write_india_archive,
)


def _create_synthetic_inputs(input_dir: Path) -> dict:
    files = {
        "tiles": '{"type":"synthetic-vector-tiles","region":"in-del-pragati-v1"}\n',
        "style": '{"version":8,"name":"AeroNavis Light"}\n',
        "glyphs": "SYNTHETIC_PBF_GLYPH_HEADER\n",
        "sprites": '{"pin":{"width":24,"height":24}}\n',
        "graph": json.dumps(
            {
                "directed_edges": [
                    ["A", "B", 1], ["B", "C", 1], ["C", "B", 1],
                    ["B", "D", 2], ["D", "C", 2], ["C", "A", 2],
                ],
                "forbidden_turns": [["A", "B", "C"]],
            }
        ) + "\n",
        "name_index": json.dumps(
            {"places": [{"name": "Pragati Maidan", "locality": "New Delhi", "node": "A"}]}
        ) + "\n",
        "car_profile": '{"profile":"car","avoid_forbidden_turns":true}\n',
        "maneuver_text": '{"DEPART":"Start driving","ARRIVE":"Arrived"}\n',
        "license_credits": "© OpenStreetMap contributors · ODbL 1.0 | Noto Sans · SIL OFL 1.1\n",
    }
    for key, content in files.items():
        p = input_dir / REQUIRED_ASSETS[key]
        p.parent.mkdir(parents=True, exist_ok=True)
        p.write_text(content, encoding="utf-8")

    return {
        "region_id": "in-del-pragati-v1",
        "version": "2026.12.24",
        "release_sequence": 1,
        "source_date": "2026-12-24",
        "minimum_app_version": "0.1.0",
        "graph_format": "synthetic-car-graph-v1",
        "component_versions": {"graph_builder": "0.1.0", "style": "1.0.0"},
        "coverage_polygon": [[[77.220, 28.610], [77.270, 28.610], [77.270, 28.635], [77.220, 28.635], [77.220, 28.610]]],
    }


def india_fixture(root: Path) -> str:
    """Test-only input shared with Android CI. The signer has no production authority."""
    inputs = root / "inputs"
    meta = _create_synthetic_inputs(inputs)
    meta["graph_format"] = INDIA_FORMAT
    graph = {
        "region_id": meta["region_id"], "version": meta["version"], "nodes": ["a", "b"],
        "junctions": {
            "a": {"label": "West gate", "lat": 28.61, "lon": 77.24},
            "b": {"label": "East gate", "lat": 28.61, "lon": 77.24043, "listings": ["Central Library · 12 Park Road"]},
        },
        "edges": [{"from": "a", "to": "b", "distance_m": 42, "one_way": True,
                   "car_allowed": True, "road_class": "residential", "instruction": "Continue to East gate"}],
    }
    (inputs / "graph.json").write_text(json.dumps(graph))
    db = sqlite3.connect(inputs / "tiles.mbtiles")
    try:
        db.executescript("""
            CREATE TABLE metadata(name TEXT, value TEXT);
            CREATE TABLE tiles(zoom_level INTEGER, tile_column INTEGER, tile_row INTEGER, tile_data BLOB);
            INSERT INTO metadata VALUES ('name','Synthetic'), ('format','pbf');
        """)
        tile = (Path(__file__).resolve().parents[2] / "android/core/maps/renderer/src/main/assets"
                / "pilot-v1/tiles/14/11707/6831.pbf").read_bytes()
        db.execute("INSERT INTO tiles VALUES (14,11707,9552,?)", (tile,))
        db.commit()
    finally:
        db.close()
    signer = TestHmacSigner("test", b"test-only")
    pack = build_deterministic_pack(inputs, root / "pack", meta, signer)
    return write_india_archive(pack, root / "india.zip", signer)


class PackBuilderTests(unittest.TestCase):
    def setUp(self) -> None:
        self.signer = TestHmacSigner(key_id="test-fixture-key-1", _secret=b"test-only-signing-secret")

    def test_signed_india_archive(self):
        with tempfile.TemporaryDirectory() as tmp:
            root = Path(tmp)
            digest = india_fixture(root)
            signer = TestHmacSigner("test", b"test-only")
            self.assertEqual(write_india_archive(root / "pack", root / "again.zip", signer), digest)
            (root / "pack" / "graph.json").write_bytes(b"changed")
            with self.assertRaises(ChecksumMismatchError):
                write_india_archive(root / "pack", root / "bad.zip", signer)

    def test_deterministic_rebuild_produces_identical_digests(self) -> None:
        with tempfile.TemporaryDirectory() as tmp:
            tmp_path = Path(tmp)
            in_dir = tmp_path / "inputs"
            meta = _create_synthetic_inputs(in_dir)

            out1 = build_deterministic_pack(in_dir, tmp_path / "pack1", meta, self.signer)
            out2 = build_deterministic_pack(in_dir, tmp_path / "pack2", meta, self.signer)

            m1 = (out1 / "manifest.json").read_bytes()
            m2 = (out2 / "manifest.json").read_bytes()
            self.assertEqual(hashlib.sha256(m1).hexdigest(), hashlib.sha256(m2).hexdigest())
            self.assertEqual((out1 / "manifest.sig").read_text(), (out2 / "manifest.sig").read_text())

            verified = verify_pack(out1, self.signer)
            self.assertEqual(verified["region_id"], "in-del-pragati-v1")

            matches, path = smoke_test_offline_pack(out1, "Pragati", "A", "C")
            self.assertEqual(len(matches), 1)
            self.assertEqual(path, ["A", "B", "D", "C"])

    def test_changed_graph_fails_checksum(self) -> None:
        with tempfile.TemporaryDirectory() as tmp:
            tmp_path = Path(tmp)
            in_dir = tmp_path / "inputs"
            meta = _create_synthetic_inputs(in_dir)
            out = build_deterministic_pack(in_dir, tmp_path / "pack", meta, self.signer)

            graph_path = out / REQUIRED_ASSETS["graph"]
            graph_path.write_text(graph_path.read_text() + " ", encoding="utf-8")
            with self.assertRaises(ChecksumMismatchError):
                verify_pack(out, self.signer)

    def test_missing_font_fails_verification(self) -> None:
        with tempfile.TemporaryDirectory() as tmp:
            tmp_path = Path(tmp)
            in_dir = tmp_path / "inputs"
            meta = _create_synthetic_inputs(in_dir)
            out = build_deterministic_pack(in_dir, tmp_path / "pack", meta, self.signer)

            (out / REQUIRED_ASSETS["glyphs"]).unlink()
            with self.assertRaises(MissingAssetError):
                verify_pack(out, self.signer)

    def test_altered_manifest_fails_signature_and_bad_graph_format_fails(self) -> None:
        with tempfile.TemporaryDirectory() as tmp:
            tmp_path = Path(tmp)
            in_dir = tmp_path / "inputs"
            meta = _create_synthetic_inputs(in_dir)
            out = build_deterministic_pack(in_dir, tmp_path / "pack", meta, self.signer)

            manifest_path = out / "manifest.json"
            manifest_path.write_text(manifest_path.read_text() + " ", encoding="utf-8")
            with self.assertRaises(SignatureError):
                verify_pack(out, self.signer)

            # Re-sign with incompatible graph_format
            meta["graph_format"] = "unknown-graph-v99"
            out_bad = build_deterministic_pack(in_dir, tmp_path / "pack_bad", meta, self.signer)
            with self.assertRaises(IncompatiblePackError):
                verify_pack(out_bad, self.signer)


if __name__ == "__main__":
    unittest.main()

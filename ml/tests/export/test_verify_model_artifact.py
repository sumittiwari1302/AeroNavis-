"""Unit tests for ml/scripts/export/verify_model_artifact.py."""

from __future__ import annotations

import hashlib
import tempfile
import unittest
from pathlib import Path

from ml.scripts.export.verify_model_artifact import (
    ArtifactVerificationError,
    verify_artifact,
)


class VerifyModelArtifactTests(unittest.TestCase):
    def test_missing_artifact_fails_without_creating_placeholder(self) -> None:
        with tempfile.TemporaryDirectory() as tmp:
            missing = Path(tmp) / "tcn_speed_change_v1_dyn_int8.tflite"
            with self.assertRaises(ArtifactVerificationError):
                verify_artifact(missing, expected_sha256="0" * 64)
            self.assertFalse(missing.exists())

    def test_matching_exported_and_android_asset_passes(self) -> None:
        with tempfile.TemporaryDirectory() as tmp:
            tmp_path = Path(tmp)
            payload = b"TFL3-synthetic-test-payload"
            sha = hashlib.sha256(payload).hexdigest()
            exported = tmp_path / "exported.tflite"
            asset = tmp_path / "asset.tflite"
            exported.write_bytes(payload)
            asset.write_bytes(payload)

            res = verify_artifact(exported, expected_sha256=sha, android_asset_path=asset)
            self.assertEqual(res.exported_sha256, sha)
            self.assertEqual(res.exported_size_bytes, len(payload))
            self.assertTrue(res.android_asset_matches)

    def test_hash_mismatch_and_asset_mismatch_fail(self) -> None:
        with tempfile.TemporaryDirectory() as tmp:
            tmp_path = Path(tmp)
            exported = tmp_path / "exported.tflite"
            asset = tmp_path / "asset.tflite"
            exported.write_bytes(b"TFL3-v1")
            asset.write_bytes(b"TFL3-v2")

            with self.assertRaises(ArtifactVerificationError):
                verify_artifact(exported, expected_sha256="f" * 64)

            with self.assertRaises(ArtifactVerificationError):
                verify_artifact(exported, android_asset_path=asset)


if __name__ == "__main__":
    unittest.main()

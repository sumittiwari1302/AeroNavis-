"""Unit tests for tools/pack-builder/verify_cdn_distribution.py."""

from __future__ import annotations

import hashlib
import json
import sys
import tempfile
import unittest
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent))
from verify_cdn_distribution import CdnVerificationError, verify_catalog


class CdnDistributionTests(unittest.TestCase):
    def _write_catalog(self, path: Path, payload: bytes, url: str = "https://cdn.example.org/pune.zip") -> None:
        sha = hashlib.sha256(payload).hexdigest()
        data = {
            "catalog_version": "1.0.0",
            "regions": [
                {
                    "region_id": "in-mh-pune-v1",
                    "name": "Pune",
                    "version": "2026.12.01",
                    "archive_bytes": len(payload),
                    "expanded_bytes": len(payload) * 2,
                    "sha256": sha,
                    "download_url": url,
                    "bbox": {"min_lat": 18.4, "min_lon": 73.7, "max_lat": 18.6, "max_lon": 73.9},
                }
            ],
        }
        path.write_text(json.dumps(data), encoding="utf-8")

    def test_metadata_only_and_live_verification_pass(self) -> None:
        with tempfile.TemporaryDirectory() as tmp:
            catalog = Path(tmp) / "all_india_regions.json"
            payload = b"PK\x03\x04pune-pack"
            self._write_catalog(catalog, payload)

            meta_checks = verify_catalog(catalog, check_live=False)
            self.assertEqual(len(meta_checks), 1)
            self.assertTrue(meta_checks[0].metadata_valid)
            self.assertFalse(meta_checks[0].live_verified)

            live_checks = verify_catalog(
                catalog,
                check_live=True,
                fetcher=lambda _url: (200, len(payload), payload),
            )
            self.assertTrue(live_checks[0].live_verified)
            self.assertEqual(live_checks[0].http_status, 200)

    def test_live_verification_rejects_http_error_or_hash_mismatch(self) -> None:
        with tempfile.TemporaryDirectory() as tmp:
            catalog = Path(tmp) / "all_india_regions.json"
            payload = b"PK\x03\x04pune-pack"
            self._write_catalog(catalog, payload)

            with self.assertRaises(CdnVerificationError):
                verify_catalog(catalog, check_live=True, fetcher=lambda _u: (404, 0, b""))

            with self.assertRaises(CdnVerificationError):
                verify_catalog(catalog, check_live=True, fetcher=lambda _u: (200, len(payload), b"CORRUPTED_DATA"))


if __name__ == "__main__":
    unittest.main()

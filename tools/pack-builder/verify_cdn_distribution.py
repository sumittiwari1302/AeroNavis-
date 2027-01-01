#!/usr/bin/env python3
"""Validate All-India catalog metadata and optionally verify live Cloudflare R2 / CDN pack endpoints."""

from __future__ import annotations

import argparse
import hashlib
import json
import re
import sys
import urllib.error
import urllib.request
from collections.abc import Callable
from dataclasses import dataclass
from pathlib import Path

SHA256_RE = re.compile(r"^[0-9a-fA-F]{64}$")

DEFAULT_CATALOG_PATH = (
    Path(__file__).resolve().parents[2]
    / "android"
    / "feature"
    / "region-manager"
    / "src"
    / "main"
    / "resources"
    / "all_india_regions.json"
)


class CdnVerificationError(Exception):
    """Raised when catalog metadata or live CDN pack verification fails."""


@dataclass(frozen=True)
class RegionEndpointCheck:
    """Verification outcome for a single regional pack entry."""

    region_id: str
    version: str
    download_url: str
    metadata_valid: bool
    http_status: int | None
    actual_bytes: int | None
    actual_sha256: str | None
    live_verified: bool
    error: str | None = None


def validate_catalog_entry(entry: dict) -> None:
    """Validate required fields, HTTPS URL, SHA-256 format, and bounding box for a catalog entry."""
    required = ("region_id", "name", "version", "archive_bytes", "expanded_bytes", "sha256", "download_url", "bbox")
    for key in required:
        if key not in entry:
            raise CdnVerificationError(f"Catalog entry missing required field '{key}': {entry}")

    url = str(entry["download_url"])
    if not url.startswith("https://"):
        raise CdnVerificationError(f"Download URL must use HTTPS for {entry['region_id']}: {url}")

    sha = str(entry["sha256"])
    if not SHA256_RE.match(sha):
        raise CdnVerificationError(f"Invalid SHA-256 format for {entry['region_id']}: {sha}")

    if int(entry["archive_bytes"]) <= 0 or int(entry["expanded_bytes"]) <= 0:
        raise CdnVerificationError(f"Non-positive byte sizes for {entry['region_id']}")

    bbox = entry["bbox"]
    if not (
        6.0 <= float(bbox["min_lat"]) < float(bbox["max_lat"]) <= 38.0
        and 68.0 <= float(bbox["min_lon"]) < float(bbox["max_lon"]) <= 98.0
    ):
        raise CdnVerificationError(f"Invalid India bounding box for {entry['region_id']}: {bbox}")


def default_http_fetcher(url: str, timeout_s: float = 15.0) -> tuple[int, int | None, bytes]:
    """Fetch `url` and return `(status_code, content_length_header, body_bytes)`."""
    req = urllib.request.Request(url, method="GET")
    with urllib.request.urlopen(req, timeout=timeout_s) as resp:
        status = getattr(resp, "status", 200)
        cl_raw = resp.headers.get("Content-Length")
        cl = int(cl_raw) if cl_raw is not None and cl_raw.isdigit() else None
        body = resp.read()
        return status, cl, body


def verify_catalog(
    catalog_path: Path = DEFAULT_CATALOG_PATH,
    check_live: bool = False,
    fetcher: Callable[[str], tuple[int, int | None, bytes]] = default_http_fetcher,
) -> list[RegionEndpointCheck]:
    """Validate `all_india_regions.json` and optionally verify live HTTP status, size, and SHA-256."""
    if not catalog_path.is_file():
        raise CdnVerificationError(f"Missing catalog file: {catalog_path}")

    catalog = json.loads(catalog_path.read_text(encoding="utf-8"))
    regions = catalog.get("regions", [])
    if not regions:
        raise CdnVerificationError("Catalog contains zero regions.")

    results: list[RegionEndpointCheck] = []
    for entry in regions:
        validate_catalog_entry(entry)
        rid = str(entry["region_id"])
        version = str(entry["version"])
        url = str(entry["download_url"])
        expected_sha = str(entry["sha256"]).lower()
        expected_bytes = int(entry["archive_bytes"])

        if not check_live:
            results.append(
                RegionEndpointCheck(
                    region_id=rid,
                    version=version,
                    download_url=url,
                    metadata_valid=True,
                    http_status=None,
                    actual_bytes=None,
                    actual_sha256=None,
                    live_verified=False,
                )
            )
            continue

        try:
            status, content_len, body = fetcher(url)
        except (OSError, urllib.error.URLError, ValueError) as exc:
            results.append(
                RegionEndpointCheck(
                    region_id=rid,
                    version=version,
                    download_url=url,
                    metadata_valid=True,
                    http_status=None,
                    actual_bytes=None,
                    actual_sha256=None,
                    live_verified=False,
                    error=f"Fetch failed: {exc}",
                )
            )
            continue

        actual_bytes = len(body)
        actual_sha = hashlib.sha256(body).hexdigest().lower()
        err: str | None = None
        if status != 200:
            err = f"Expected HTTP 200, got {status}"
        elif content_len is not None and content_len != actual_bytes:
            err = f"Content-Length header ({content_len}) != downloaded bytes ({actual_bytes})"
        elif actual_bytes != expected_bytes:
            err = f"Archive bytes ({actual_bytes}) != catalog archive_bytes ({expected_bytes})"
        elif actual_sha != expected_sha:
            err = f"SHA-256 ({actual_sha}) != catalog sha256 ({expected_sha})"

        results.append(
            RegionEndpointCheck(
                region_id=rid,
                version=version,
                download_url=url,
                metadata_valid=True,
                http_status=status,
                actual_bytes=actual_bytes,
                actual_sha256=actual_sha,
                live_verified=(err is None),
                error=err,
            )
        )

    if check_live and any(not r.live_verified for r in results):
        failures = [f"{r.region_id}: {r.error}" for r in results if not r.live_verified]
        raise CdnVerificationError("Live CDN verification failed: " + "; ".join(failures))
    return results


def main(argv: list[str] | None = None) -> int:
    parser = argparse.ArgumentParser(description="Validate offline region catalog and optional live CDN URLs.")
    parser.add_argument("--catalog", type=Path, default=DEFAULT_CATALOG_PATH)
    parser.add_argument("--check-live", action="store_true", help="Fetch each HTTPS URL and verify size + SHA-256.")
    args = parser.parse_args(argv)

    checks = verify_catalog(catalog_path=args.catalog, check_live=args.check_live)
    print(
        json.dumps(
            {
                "region_count": len(checks),
                "all_metadata_valid": all(c.metadata_valid for c in checks),
                "live_checked": args.check_live,
                "all_live_verified": all(c.live_verified for c in checks) if args.check_live else False,
            },
            indent=2,
        )
    )
    return 0


if __name__ == "__main__":
    try:
        raise SystemExit(main())
    except CdnVerificationError as exc:
        print(f"CDN VERIFICATION FAILED: {exc}", file=sys.stderr)
        raise SystemExit(1)

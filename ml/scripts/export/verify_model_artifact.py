#!/usr/bin/env python3
"""Verify exported LiteRT/TFLite model artifacts and Android asset parity without fabricating files."""

from __future__ import annotations

import argparse
import hashlib
import json
import sys
from dataclasses import dataclass
from pathlib import Path


class ArtifactVerificationError(Exception):
    """Raised when a model artifact is missing, unreadable, or fails SHA-256 verification."""


@dataclass(frozen=True)
class ArtifactVerificationResult:
    """Verification result for an exported model and optional bundled Android asset."""

    exported_path: Path
    exported_sha256: str
    exported_size_bytes: int
    expected_sha256: str | None
    android_asset_path: Path | None
    android_asset_sha256: str | None
    android_asset_matches: bool | None


def compute_file_sha256_and_size(path: Path) -> tuple[str, int]:
    """Compute exact lowercase SHA-256 hex digest and byte size for an existing file."""
    if not path.is_file():
        raise ArtifactVerificationError(f"Missing model artifact: {path}")
    digest = hashlib.sha256()
    total_bytes = 0
    with path.open("rb") as handle:
        while True:
            chunk = handle.read(65536)
            if not chunk:
                break
            digest.update(chunk)
            total_bytes += len(chunk)
    return digest.hexdigest(), total_bytes


def verify_artifact(
    exported_path: Path,
    expected_sha256: str | None = None,
    android_asset_path: Path | None = None,
) -> ArtifactVerificationResult:
    """Verify that `exported_path` exists, matches `expected_sha256`, and matches `android_asset_path`."""
    exported_sha, exported_size = compute_file_sha256_and_size(exported_path)
    if expected_sha256 is not None:
        normalized_expected = expected_sha256.strip().lower()
        if exported_sha != normalized_expected:
            raise ArtifactVerificationError(
                f"SHA-256 mismatch for {exported_path}: expected {normalized_expected}, got {exported_sha}"
            )

    asset_sha: str | None = None
    asset_matches: bool | None = None
    if android_asset_path is not None:
        asset_sha, _ = compute_file_sha256_and_size(android_asset_path)
        asset_matches = asset_sha == exported_sha
        if not asset_matches:
            raise ArtifactVerificationError(
                f"Android asset SHA-256 mismatch: exported={exported_sha}, android_asset={asset_sha}"
            )

    return ArtifactVerificationResult(
        exported_path=exported_path,
        exported_sha256=exported_sha,
        exported_size_bytes=exported_size,
        expected_sha256=expected_sha256.strip().lower() if expected_sha256 else None,
        android_asset_path=android_asset_path,
        android_asset_sha256=asset_sha,
        android_asset_matches=asset_matches,
    )


def main(argv: list[str] | None = None) -> int:
    parser = argparse.ArgumentParser(description="Verify LiteRT/TFLite artifact SHA-256 and Android asset parity.")
    parser.add_argument("--exported", type=Path, required=True, help="Path to exported .tflite artifact.")
    parser.add_argument("--expected-sha256", type=str, default=None, help="Expected 64-char SHA-256 hex digest.")
    parser.add_argument("--android-asset", type=Path, default=None, help="Optional bundled Android asset path.")
    args = parser.parse_args(argv)

    result = verify_artifact(
        exported_path=args.exported,
        expected_sha256=args.expected_sha256,
        android_asset_path=args.android_asset,
    )
    print(
        json.dumps(
            {
                "exported_path": str(result.exported_path),
                "exported_sha256": result.exported_sha256,
                "exported_size_bytes": result.exported_size_bytes,
                "expected_sha256": result.expected_sha256,
                "android_asset_path": str(result.android_asset_path) if result.android_asset_path else None,
                "android_asset_sha256": result.android_asset_sha256,
                "android_asset_matches": result.android_asset_matches,
            },
            indent=2,
        )
    )
    return 0


if __name__ == "__main__":
    try:
        raise SystemExit(main())
    except ArtifactVerificationError as exc:
        print(f"VERIFICATION FAILED: {exc}", file=sys.stderr)
        raise SystemExit(1)

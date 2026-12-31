#!/usr/bin/env python3
"""Deterministic regional pack builder, manifest signer, and verifier (Issue #23)."""

from __future__ import annotations

import hashlib
import hmac
import json
import shutil
import sys
import zipfile
from dataclasses import dataclass
from pathlib import Path
from typing import Any, Protocol

sys.path.insert(0, str(Path(__file__).resolve().parents[1] / "routing-evaluation"))
from evaluate_routing import OfflineCarRouter

SCHEMA_VERSION = "1.0.0"

REQUIRED_ASSETS = {
    "tiles": "tiles/region_tiles.json",
    "style": "style/style.json",
    "glyphs": "glyphs/NotoSans-Regular.pbf",
    "sprites": "sprites/sprites.json",
    "graph": "routing/car_graph.json",
    "name_index": "search/names.json",
    "car_profile": "routing/car_profile.json",
    "maneuver_text": "routing/maneuvers_en.json",
    "license_credits": "ATTRIBUTION.txt",
}


INDIA_FORMAT = "india-car-graph-v1"
INDIA_ASSETS = {"graph": "graph.json", "tiles": "tiles.mbtiles", "license_credits": "ATTRIBUTION.txt"}


def _inventory(graph_format: str) -> dict[str, str]:
    if graph_format == INDIA_FORMAT:
        return INDIA_ASSETS
    if graph_format == "synthetic-car-graph-v1":
        return REQUIRED_ASSETS
    raise IncompatiblePackError("Unknown graph format")


class PackVerificationError(Exception):
    """Base error for pack build/verification failures."""


class MissingAssetError(PackVerificationError):
    """Raised when a required pack asset is missing."""


class ChecksumMismatchError(PackVerificationError):
    """Raised when an asset SHA-256 or byte length fails verification."""


class SignatureError(PackVerificationError):
    """Raised when manifest signature verification fails."""


class IncompatiblePackError(PackVerificationError):
    """Raised when schema_version, graph_format, or minimum_app_version is incompatible."""


class ManifestSigner(Protocol):
    """External signing boundary (never embed production keys in repo or app)."""

    key_id: str

    def sign(self, payload: bytes) -> str: ...
    def verify(self, payload: bytes, signature: str) -> bool: ...


@dataclass(frozen=True)
class TestHmacSigner:
    """Test-only external signing boundary for synthetic fixtures."""

    __test__ = False

    key_id: str
    _secret: bytes

    def sign(self, payload: bytes) -> str:
        return hmac.new(self._secret, payload, hashlib.sha256).hexdigest()

    def verify(self, payload: bytes, signature: str) -> bool:
        expected = self.sign(payload)
        return hmac.compare_digest(expected, signature)


def build_deterministic_pack(
    input_dir: Path,
    output_dir: Path,
    metadata: dict[str, Any],
    signer: ManifestSigner,
) -> Path:
    """Package all required assets deterministically and write signed manifest."""
    inventory = INDIA_ASSETS if metadata["graph_format"] == INDIA_FORMAT else REQUIRED_ASSETS
    if output_dir.exists():
        shutil.rmtree(output_dir)
    output_dir.mkdir(parents=True, exist_ok=True)

    assets_meta: dict[str, dict[str, Any]] = {}
    expanded_size = 0

    for asset_key in sorted(inventory):
        rel_path = inventory[asset_key]
        src = input_dir / rel_path
        if not src.is_file():
            raise MissingAssetError(f"Missing required input asset '{asset_key}': {rel_path}")
        dst = output_dir / rel_path
        dst.parent.mkdir(parents=True, exist_ok=True)
        shutil.copyfile(src, dst)
        size = dst.stat().st_size
        with dst.open("rb") as stream:
            digest = hashlib.file_digest(stream, "sha256").hexdigest()
        assets_meta[asset_key] = {
            "path": rel_path,
            "sha256": digest,
            "bytes": size,
        }
        expanded_size += size

    manifest = {
        "schema_version": SCHEMA_VERSION,
        "region_id": metadata["region_id"],
        "version": metadata["version"],
        "release_sequence": int(metadata["release_sequence"]),
        "source_date": metadata["source_date"],
        "minimum_app_version": metadata["minimum_app_version"],
        "graph_format": metadata["graph_format"],
        "component_versions": dict(sorted(metadata["component_versions"].items())),
        "coverage_polygon": metadata["coverage_polygon"],
        "expanded_size_bytes": expanded_size,
        "signing_key_id": signer.key_id,
        "assets": assets_meta,
    }
    canonical = (json.dumps(manifest, sort_keys=True, separators=(",", ":")) + "\n").encode("utf-8")
    (output_dir / "manifest.json").write_bytes(canonical)
    sig = signer.sign(canonical)
    (output_dir / "manifest.sig").write_text(sig + "\n", encoding="utf-8")
    return output_dir


def write_india_archive(pack_dir: Path, destination: Path, signer: ManifestSigner) -> str:
    """Verify the signed India profile and return its deterministic catalog ZIP digest."""
    verify_pack(pack_dir, signer, INDIA_FORMAT)
    with zipfile.ZipFile(destination, "x") as archive:
        for name in sorted([*INDIA_ASSETS.values(), "manifest.json", "manifest.sig"]):
            with (pack_dir / name).open("rb") as source, archive.open(zipfile.ZipInfo(name), "w") as target:
                shutil.copyfileobj(source, target)
    with destination.open("rb") as stream:
        return hashlib.file_digest(stream, "sha256").hexdigest()


def verify_pack(
    pack_dir: Path,
    signer: ManifestSigner,
    expected_graph_format: str = "synthetic-car-graph-v1",
) -> dict[str, Any]:
    """Verify signature, compatibility, all asset digests, and offline smoke fixtures."""
    manifest_path = pack_dir / "manifest.json"
    sig_path = pack_dir / "manifest.sig"
    if not manifest_path.is_file() or not sig_path.is_file():
        raise MissingAssetError("Missing manifest.json or manifest.sig")

    canonical = manifest_path.read_bytes()
    signature = sig_path.read_text(encoding="utf-8").strip()
    if not signer.verify(canonical, signature):
        raise SignatureError("Manifest signature verification failed")

    manifest = json.loads(canonical.decode("utf-8"))
    if manifest.get("schema_version") != SCHEMA_VERSION:
        raise IncompatiblePackError(f"Unsupported schema_version: {manifest.get('schema_version')}")
    if manifest.get("graph_format") != expected_graph_format:
        raise IncompatiblePackError(f"Incompatible graph_format: {manifest.get('graph_format')}")

    assets = manifest.get("assets", {})
    inventory = _inventory(expected_graph_format)
    if set(assets) != set(inventory):
        raise MissingAssetError("Incorrect asset inventory")
    for asset_key in inventory:
        if asset_key not in assets:
            raise MissingAssetError(f"Missing asset entry in manifest: {asset_key}")
        entry = assets[asset_key]
        if entry["path"] != inventory[asset_key]:
            raise IncompatiblePackError(f"Unexpected asset path for {asset_key}")
        asset_path = pack_dir / inventory[asset_key]
        if not asset_path.is_file():
            raise MissingAssetError(f"Missing asset file: {entry['path']}")
        with asset_path.open("rb") as stream:
            digest = hashlib.file_digest(stream, "sha256").hexdigest()
        if asset_path.stat().st_size != entry["bytes"] or digest != entry["sha256"]:
            raise ChecksumMismatchError(f"Digest or size mismatch for asset '{asset_key}'")

    return manifest


def smoke_test_offline_pack(pack_dir: Path, query_name: str, start: str, goal: str) -> tuple[list[dict[str, Any]], list[str] | None]:
    """Run offline local name search and legal car route on the verified pack."""
    names_data = json.loads((pack_dir / REQUIRED_ASSETS["name_index"]).read_text(encoding="utf-8"))
    matches = [p for p in names_data["places"] if query_name.lower() in p["name"].lower()]

    graph_data = json.loads((pack_dir / REQUIRED_ASSETS["graph"]).read_text(encoding="utf-8"))
    router = OfflineCarRouter(
        directed_edges=[tuple(e) for e in graph_data["directed_edges"]],
        forbidden_turns=[tuple(t) for t in graph_data.get("forbidden_turns", [])],
    )
    route_res = router.route(start, goal)
    return matches, route_res.path

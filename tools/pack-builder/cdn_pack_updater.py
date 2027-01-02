#!/usr/bin/env python3
"""Package All-India region packs (.mbtiles + graph.json), optionally upload to R2/S3, and update all_india_regions.json."""

from __future__ import annotations

import argparse
import hashlib
import json
import os
import shutil
import subprocess
import sys
import zipfile
from collections.abc import Callable, Mapping
from dataclasses import dataclass
from datetime import UTC, datetime
from pathlib import Path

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
SCHEMA_VERSION = "1.0.0"
DEFAULT_MIN_APP_VERSION = "0.1.0"
DEFAULT_ATTRIBUTION = "© OpenStreetMap contributors (ODbL 1.0)"


class PackBuildError(Exception):
    """Raised when region pack packaging, credential lookup, or upload fails."""


@dataclass(frozen=True)
class PackagedRegionArchive:
    """Metadata for a packaged regional `.mbtiles` + `graph.json` archive."""

    region_id: str
    version: str
    archive_path: Path
    archive_bytes: int
    expanded_bytes: int
    sha256: str
    download_url: str
    object_key: str = ""


@dataclass(frozen=True)
class UploadConfig:
    """S3-compatible (Cloudflare R2 / AWS S3) upload configuration read from env vars."""

    provider: str
    bucket: str
    endpoint_url: str | None
    cdn_base_url: str
    access_key_id: str
    secret_access_key: str


def compute_sha256_and_size(file_path: Path) -> tuple[str, int]:
    """Compute exact lowercase SHA-256 hex digest and byte size for `file_path`."""
    if not file_path.is_file():
        raise PackBuildError(f"Archive file does not exist: {file_path}")
    digest = hashlib.sha256()
    total_bytes = 0
    with file_path.open("rb") as handle:
        while True:
            chunk = handle.read(65536)
            if not chunk:
                break
            digest.update(chunk)
            total_bytes += len(chunk)
    return digest.hexdigest(), total_bytes


def _validate_region_inputs(
    region_id: str,
    version: str,
    mbtiles_path: Path,
    graph_path: Path,
    require_non_empty_edges: bool = False,
) -> dict:
    """Validate non-empty map tiles, routing graph structure, and region/version consistency."""
    if not mbtiles_path.is_file():
        raise PackBuildError(f"Missing required tiles.mbtiles for '{region_id}' in {mbtiles_path.parent}")
    if mbtiles_path.stat().st_size == 0:
        raise PackBuildError(f"Empty tiles.mbtiles for '{region_id}' in {mbtiles_path.parent}")
    if not graph_path.is_file():
        raise PackBuildError(f"Missing required graph.json for '{region_id}' in {graph_path.parent}")

    try:
        graph = json.loads(graph_path.read_text(encoding="utf-8"))
    except (OSError, json.JSONDecodeError) as exc:
        raise PackBuildError(f"Invalid graph.json for '{region_id}': {exc}") from exc

    if not isinstance(graph, dict):
        raise PackBuildError(f"graph.json root must be a JSON object for '{region_id}'")
    nodes = graph.get("nodes")
    edges = graph.get("edges")
    if not isinstance(nodes, list) or len(nodes) == 0:
        raise PackBuildError(f"graph.json must contain non-empty 'nodes' for '{region_id}'")
    if not isinstance(edges, list) or (require_non_empty_edges and len(edges) == 0):
        raise PackBuildError(f"graph.json must contain valid 'edges' for '{region_id}'")
    if "region_id" in graph and graph["region_id"] != region_id:
        raise PackBuildError(
            f"graph.json region_id '{graph['region_id']}' does not match '{region_id}'"
        )
    if "version" in graph and graph["version"] != version:
        raise PackBuildError(
            f"graph.json version '{graph['version']}' does not match '{version}'"
        )
    return graph


def package_region_pack(
    region_id: str,
    version: str,
    input_dir: Path,
    output_dir: Path,
    cdn_base_url: str,
    region_name: str | None = None,
    attribution: str = DEFAULT_ATTRIBUTION,
    minimum_app_version: str = DEFAULT_MIN_APP_VERSION,
    build_timestamp: str | None = None,
    object_prefix_template: str = "",
    require_non_empty_edges: bool = False,
) -> PackagedRegionArchive:
    """Package `<region_id>`'s `tiles.mbtiles`, `graph.json`, and `manifest.json` into a deterministic zip archive."""
    mbtiles_path = input_dir / "tiles.mbtiles"
    graph_path = input_dir / "graph.json"
    _validate_region_inputs(
        region_id=region_id,
        version=version,
        mbtiles_path=mbtiles_path,
        graph_path=graph_path,
        require_non_empty_edges=require_non_empty_edges,
    )

    output_dir.mkdir(parents=True, exist_ok=True)
    archive_name = f"{region_id}-{version}.zip"
    archive_path = output_dir / archive_name

    tiles_bytes = mbtiles_path.read_bytes()
    graph_bytes = graph_path.read_bytes()
    attribution_path = input_dir / "ATTRIBUTION.txt"
    attribution_bytes = (
        attribution_path.read_bytes()
        if attribution_path.is_file()
        else (attribution.strip() + "\n").encode("utf-8")
    )
    resolved_attribution = attribution_bytes.decode("utf-8").strip() or DEFAULT_ATTRIBUTION

    manifest = {
        "schema_version": SCHEMA_VERSION,
        "region_id": region_id,
        "region_name": region_name or region_id,
        "version": version,
        "map_file": "tiles.mbtiles",
        "routing_file": "graph.json",
        "file_sizes": {
            "tiles.mbtiles": len(tiles_bytes),
            "graph.json": len(graph_bytes),
            "ATTRIBUTION.txt": len(attribution_bytes),
        },
        "sha256": {
            "tiles.mbtiles": hashlib.sha256(tiles_bytes).hexdigest(),
            "graph.json": hashlib.sha256(graph_bytes).hexdigest(),
            "ATTRIBUTION.txt": hashlib.sha256(attribution_bytes).hexdigest(),
        },
        "build_timestamp": build_timestamp or datetime.now(UTC).strftime("%Y-%m-%dT%H:%M:%SZ"),
        "attribution": resolved_attribution,
        "minimum_app_version": minimum_app_version,
    }
    manifest_bytes = (json.dumps(manifest, indent=2, sort_keys=True) + "\n").encode("utf-8")

    entries = [
        ("tiles.mbtiles", tiles_bytes),
        ("graph.json", graph_bytes),
        ("ATTRIBUTION.txt", attribution_bytes),
        ("manifest.json", manifest_bytes),
    ]
    expanded_bytes = sum(len(data) for _, data in entries)
    with zipfile.ZipFile(archive_path, "w", compression=zipfile.ZIP_DEFLATED) as zf:
        for arcname, data in entries:
            info = zipfile.ZipInfo(filename=arcname, date_time=(2026, 12, 1, 0, 0, 0))
            info.compress_type = zipfile.ZIP_DEFLATED
            zf.writestr(info, data)

    sha256_hex, archive_bytes = compute_sha256_and_size(archive_path)
    prefix = object_prefix_template.format(region_id=region_id, version=version).strip("/")
    object_key = f"{prefix}/{archive_name}" if prefix else archive_name
    download_url = f"{cdn_base_url.rstrip('/')}/{object_key}"
    return PackagedRegionArchive(
        region_id=region_id,
        version=version,
        archive_path=archive_path,
        archive_bytes=archive_bytes,
        expanded_bytes=expanded_bytes,
        sha256=sha256_hex,
        download_url=download_url,
        object_key=object_key,
    )


def resolve_upload_config(
    provider: str,
    cdn_base_url: str,
    environ: Mapping[str, str] | None = None,
) -> UploadConfig:
    """Resolve R2/S3 credentials strictly from environment variables (never hardcoded)."""
    env = os.environ if environ is None else environ
    norm_provider = provider.strip().lower()
    if norm_provider not in {"r2", "s3"}:
        raise PackBuildError(f"Unsupported upload provider '{provider}'; expected 'r2' or 's3'.")

    if norm_provider == "r2":
        account_id = env.get("CLOUDFLARE_ACCOUNT_ID", "").strip()
        bucket = env.get("CLOUDFLARE_R2_BUCKET", "").strip()
        access_key = env.get("CLOUDFLARE_R2_ACCESS_KEY_ID", "").strip() or env.get("AWS_ACCESS_KEY_ID", "").strip()
        secret_key = env.get("CLOUDFLARE_R2_SECRET_ACCESS_KEY", "").strip() or env.get("AWS_SECRET_ACCESS_KEY", "").strip()
        if not account_id or not bucket or not access_key or not secret_key:
            raise PackBuildError(
                "Missing Cloudflare R2 environment variables: require CLOUDFLARE_ACCOUNT_ID, "
                "CLOUDFLARE_R2_BUCKET, and CLOUDFLARE_R2_ACCESS_KEY_ID / CLOUDFLARE_R2_SECRET_ACCESS_KEY."
            )
        endpoint_url = f"https://{account_id}.r2.cloudflarestorage.com"
        return UploadConfig(
            provider="r2",
            bucket=bucket,
            endpoint_url=endpoint_url,
            cdn_base_url=cdn_base_url.rstrip("/"),
            access_key_id=access_key,
            secret_access_key=secret_key,
        )

    bucket = env.get("AWS_S3_BUCKET", "").strip()
    access_key = env.get("AWS_ACCESS_KEY_ID", "").strip()
    secret_key = env.get("AWS_SECRET_ACCESS_KEY", "").strip()
    if not bucket or not access_key or not secret_key:
        raise PackBuildError(
            "Missing AWS S3 environment variables: require AWS_S3_BUCKET, AWS_ACCESS_KEY_ID, and AWS_SECRET_ACCESS_KEY."
        )
    return UploadConfig(
        provider="s3",
        bucket=bucket,
        endpoint_url=None,
        cdn_base_url=cdn_base_url.rstrip("/"),
        access_key_id=access_key,
        secret_access_key=secret_key,
    )


def upload_archive_via_aws_cli(
    archive: PackagedRegionArchive,
    config: UploadConfig,
    runner: Callable[..., subprocess.CompletedProcess[str]] = subprocess.run,
) -> None:
    """Upload a packaged region archive to R2 or S3 using the `aws` CLI."""
    if shutil.which("aws") is None:
        raise PackBuildError("`aws` CLI not found in PATH; install AWS CLI to upload packs.")
    key = archive.object_key or archive.archive_path.name
    dest = f"s3://{config.bucket}/{key}"
    cmd = ["aws", "s3", "cp", str(archive.archive_path), dest, "--content-type", "application/zip"]
    if config.endpoint_url:
        cmd.extend(["--endpoint-url", config.endpoint_url])
    env = dict(os.environ)
    env["AWS_ACCESS_KEY_ID"] = config.access_key_id
    env["AWS_SECRET_ACCESS_KEY"] = config.secret_access_key
    result = runner(cmd, env=env, capture_output=True, text=True, check=False)
    if result.returncode != 0:
        raise PackBuildError(f"Upload failed for {archive.region_id}: {result.stderr.strip()}")


def update_catalog_manifest(
    catalog_path: Path,
    packaged: list[PackagedRegionArchive],
    cdn_base_url: str | None = None,
    dry_run: bool = False,
) -> dict:
    """Update `all_india_regions.json` entries with real CDN URL, SHA-256, byte sizes, and version."""
    if not catalog_path.is_file():
        raise PackBuildError(f"Missing catalog file: {catalog_path}")

    catalog = json.loads(catalog_path.read_text(encoding="utf-8"))
    by_id = {p.region_id: p for p in packaged}
    if cdn_base_url:
        catalog["cdn_base_url"] = cdn_base_url.rstrip("/")

    for entry in catalog.get("regions", []):
        rid = entry.get("region_id")
        if rid in by_id:
            item = by_id[rid]
            entry["version"] = item.version
            entry["archive_bytes"] = item.archive_bytes
            entry["expanded_bytes"] = item.expanded_bytes
            entry["sha256"] = item.sha256
            entry["download_url"] = item.download_url

    if not dry_run:
        catalog_path.write_text(json.dumps(catalog, indent=2) + "\n", encoding="utf-8")
    return catalog


def run_cli(argv: list[str] | None = None) -> int:
    """CLI entrypoint for packaging All-India region packs and updating the CDN manifest."""
    parser = argparse.ArgumentParser(description="Package All-India region packs and update CDN manifest.")
    parser.add_argument("--input-root", type=Path, required=True, help="Directory with `<region_id>/tiles.mbtiles` and `graph.json`.")
    parser.add_argument("--output-dir", type=Path, required=True, help="Output directory for versioned zip archives.")
    parser.add_argument("--catalog", type=Path, default=DEFAULT_CATALOG_PATH, help="Path to all_india_regions.json.")
    parser.add_argument("--version", type=str, default="2026.12.01", help="Pack version tag.")
    parser.add_argument("--cdn-base-url", type=str, default="https://cdn.aeronavis.org/regions/india/v1", help="Public HTTPS CDN base URL.")
    parser.add_argument("--upload", choices=["r2", "s3"], default=None, help="Optional CDN storage provider.")
    parser.add_argument("--dry-run", action="store_true", help="Build and validate without writing catalog or uploading.")
    args = parser.parse_args(argv)

    if not args.input_root.is_dir():
        raise PackBuildError(f"Input root does not exist: {args.input_root}")

    upload_cfg = (
        resolve_upload_config(args.upload, args.cdn_base_url)
        if (args.upload and not args.dry_run)
        else None
    )

    packaged: list[PackagedRegionArchive] = []
    for region_dir in sorted(p for p in args.input_root.iterdir() if p.is_dir()):
        item = package_region_pack(
            region_id=region_dir.name,
            version=args.version,
            input_dir=region_dir,
            output_dir=args.output_dir,
            cdn_base_url=args.cdn_base_url,
        )
        if upload_cfg is not None:
            upload_archive_via_aws_cli(item, upload_cfg)
        packaged.append(item)

    if not packaged:
        raise PackBuildError(f"No region subdirectories found in {args.input_root}")

    update_catalog_manifest(
        catalog_path=args.catalog,
        packaged=packaged,
        cdn_base_url=args.cdn_base_url,
        dry_run=args.dry_run,
    )
    return 0


if __name__ == "__main__":
    try:
        raise SystemExit(run_cli())
    except PackBuildError as exc:
        print(f"ERROR: {exc}", file=sys.stderr)
        raise SystemExit(1)

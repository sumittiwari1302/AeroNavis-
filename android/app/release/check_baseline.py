"""Enforce the offline baseline on APKs. This does not authorize publication."""

import argparse
import hashlib
import os
import subprocess
from pathlib import Path
from zipfile import ZipFile

PACKAGE = "org.aeronavis.app"
PERMISSIONS = {
    "android.permission.ACCESS_COARSE_LOCATION",
    "android.permission.ACCESS_FINE_LOCATION",
    "android.permission.FOREGROUND_SERVICE",
    "android.permission.FOREGROUND_SERVICE_LOCATION",
    "android.permission.POST_NOTIFICATIONS",
    PACKAGE + ".DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION",
}
NOTICES = Path(__file__).resolve().parents[2] / "feature/summary/src/main/resources/notices"


def verify_manifest(dump: str) -> None:
    """Inspect compiled XML from Build Tools 36. Each element precedes its own attributes."""
    elements = []
    for line in dump.splitlines():
        line = line.strip()
        if line.startswith("E: "):
            elements.append((line.split()[1], {}))
        elif line.startswith("A: "):
            key, sep, value = line[3:].partition("=")
            if not sep or not elements:
                raise ValueError("Malformed manifest dump")
            key = key.removeprefix("http://schemas.android.com/apk/res/android:").split("(")[0]
            elements[-1][1][key] = value.split(" (Raw:")[0].strip('"')

    [manifest] = [attrs for tag, attrs in elements if tag == "manifest"]
    [app] = [attrs for tag, attrs in elements if tag == "application"]
    if manifest.get("package") != PACKAGE or app.get("debuggable", "false") != "false":
        raise ValueError("Incorrect application ID or debuggable release")
    if any(app.get(key) != "false" for key in ("allowBackup", "fullBackupContent", "usesCleartextTraffic")):
        raise ValueError("Backup or cleartext policy changed")
    if not app.get("dataExtractionRules", "").startswith("@0x"):
        raise ValueError("Missing data extraction rules")
    permissions = {a.get("name") for tag, a in elements if tag.startswith("uses-permission")}
    if permissions != PERMISSIONS:
        raise ValueError("Release permission set changed")
    launcher = trip = False
    for tag, attrs in elements:
        if tag not in {"activity", "activity-alias", "service", "provider", "receiver"}:
            continue
        name = attrs.get("name")
        exported = attrs.get("exported")
        if tag == "activity" and name == PACKAGE + ".MainActivity":
            launcher = exported == "true"
        elif tag == "service" and name == PACKAGE + ".TripService":
            trip = exported == "false" and attrs.get("foregroundServiceType") == "0x00000008"
        elif exported != "false" and not (
            tag == "receiver" and name == "androidx.profileinstaller.ProfileInstallReceiver"
            and attrs.get("permission") == "android.permission.DUMP"
        ):
            raise ValueError("Unexpected exported component")
    if not launcher or not trip:
        raise ValueError("Launcher or private location service missing or misconfigured")


def verify_apk(path: Path, *, release: bool = False) -> None:
    with ZipFile(path) as apk:
        names = apk.namelist()
        if "AndroidManifest.xml" not in names or "classes.dex" not in names or len(names) != len(set(names)):
            raise ValueError("Expected an Android application APK without duplicate entries")
        reviewed = {}
        if release:
            inventory = Path(__file__).resolve().parents[2] / "core/maps/renderer/src/main/assets/pilot-v1/inventory.sha256"
            for row in inventory.read_text().splitlines():
                digest, asset = row.split("  ", 1)
                if asset in {"fonts/Pilot/0-255.pbf", "fonts/Pilot/2304-2559.pbf",
                              "NotoSans-OFL.txt", "NotoSansDevanagari-OFL.txt"}:
                    reviewed["assets/" + asset] = digest
            if len(reviewed) != 4:
                raise ValueError("Incomplete offline font inventory")
        for item in apk.infolist():
            name = item.filename.lower()
            if item.is_dir():
                continue
            if name.endswith((".tflite", ".onnx", ".pt", ".pth")):
                raise ValueError(f"Unapproved model: {name}")
            if release and name.startswith("assets/") and item.filename not in reviewed and name not in {
                "assets/dexopt/baseline.prof", "assets/dexopt/baseline.profm"
            }:
                raise ValueError(f"Unreviewed release asset: {name}")
            if name.startswith(("assets/", "res/raw/")):
                with apk.open(item) as asset:
                    if asset.read(8)[4:] == b"TFL3":
                        raise ValueError(f"Unapproved LiteRT asset: {name}")
        if release:
            for notice in ("privacy.txt", "terms.txt", "attribution.txt"):
                entry = "notices/" + notice
                if entry not in names or apk.read(entry) != (NOTICES / notice).read_bytes():
                    raise ValueError(f"Missing or stale offline notice: {notice}")
            for name, digest in reviewed.items():
                if name not in names or hashlib.sha256(apk.read(name)).hexdigest() != digest:
                    raise ValueError(f"Missing or modified offline font or license: {name}")
    if release:
        aapt = Path(os.environ["ANDROID_HOME"]) / "build-tools/36.0.0/aapt2"
        verify_manifest(subprocess.check_output(
            [aapt, "dump", "xmltree", "--file", "AndroidManifest.xml", path], text=True
        ))


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--release", action="store_true")
    parser.add_argument("apks", nargs="+", type=Path)
    args = parser.parse_args()
    for apk in args.apks:
        verify_apk(apk, release=args.release)
        print(f"Baseline-only APK check passed: {apk}")

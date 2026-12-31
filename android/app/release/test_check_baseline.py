import unittest
from pathlib import Path
from tempfile import TemporaryDirectory
from zipfile import ZipFile

from android.app.release.check_baseline import (
    NOTICES,
    PACKAGE,
    PERMISSIONS,
    verify_apk,
    verify_manifest,
)


def compiled_manifest():
    elements = [("manifest", {"package": PACKAGE})]
    elements.extend(("uses-permission", {"name": permission}) for permission in sorted(PERMISSIONS))
    elements.extend([
        ("application", {"allowBackup": "false", "fullBackupContent": "false",
                         "usesCleartextTraffic": "false", "dataExtractionRules": "@0x7f0c0000"}),
        ("activity", {"name": PACKAGE + ".MainActivity", "exported": "true"}),
        ("service", {"name": PACKAGE + ".TripService", "exported": "false",
                     "foregroundServiceType": "0x00000008"}),
    ])
    return "\n".join(
        f"E: {tag} (line=1)\n" + "\n".join(f"A: {k}={v}" for k, v in attrs.items())
        for tag, attrs in elements
    )


class ReleaseChecks(unittest.TestCase):
    def test_manifest_rejects_privacy_regressions(self):
        dump = compiled_manifest()
        verify_manifest(dump)
        for changed in (
            dump + "\nE: uses-permission-sdk-23\nA: name=android.permission.INTERNET",
            dump.replace("E: application", "E: application\nA: debuggable=true"),
            dump.replace("allowBackup=false", "allowBackup=true"),
            dump.replace("usesCleartextTraffic=false", "usesCleartextTraffic=true"),
            dump.replace("exported=false", "exported=true"),
            dump + "\nE: receiver\nA: name=Other\nA: exported=true",
            "",
        ):
            with self.subTest(changed=changed), self.assertRaises(ValueError):
                verify_manifest(changed)

    def test_release_rejects_pilot_archive_and_missing_notices(self):
        with TemporaryDirectory() as root:
            path = Path(root) / "test.apk"
            with ZipFile(path, "w") as apk:
                apk.writestr("AndroidManifest.xml", b"fixture")
                apk.writestr("classes.dex", b"fixture")
            with self.assertRaisesRegex(ValueError, "notice"):
                verify_apk(path, release=True)
            with ZipFile(path, "a") as apk:
                apk.writestr("assets/pilot-1.zip", b"fixture")
            verify_apk(path)
            with self.assertRaisesRegex(ValueError, "asset"):
                verify_apk(path, release=True)
            with ZipFile(path, "a") as apk:
                apk.writestr("res/raw/disguised.bin", b"0000TFL3")
            with self.assertRaisesRegex(ValueError, "LiteRT"):
                verify_apk(path)

    def test_release_requires_verified_fonts_and_licenses(self):
        assets = Path(__file__).resolve().parents[2] / "core/maps/renderer/src/main/assets/pilot-v1"
        with TemporaryDirectory() as root:
            path = Path(root) / "test.apk"
            for bad in ("fonts/Pilot/0-255.pbf", "NotoSans-OFL.txt"):
                with ZipFile(path, "w") as apk:
                    apk.writestr("AndroidManifest.xml", b"fixture")
                    apk.writestr("classes.dex", b"fixture")
                    for notice in ("privacy.txt", "terms.txt", "attribution.txt"):
                        apk.write(NOTICES / notice, "notices/" + notice)
                    for entry in ("fonts/Pilot/0-255.pbf", "fonts/Pilot/2304-2559.pbf",
                                  "NotoSans-OFL.txt", "NotoSansDevanagari-OFL.txt"):
                        apk.writestr("assets/" + entry, b"changed" if entry == bad else (assets / entry).read_bytes())
                with self.assertRaisesRegex(ValueError, "font or license"):
                    verify_apk(path, release=True)

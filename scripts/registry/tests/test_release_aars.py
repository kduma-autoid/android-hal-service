"""Check which libraries remain downloadable from GitHub Releases."""
import subprocess
import sys
import tempfile
import unittest
from pathlib import Path
from zipfile import ZipFile


SCRIPT = Path(__file__).resolve().parents[2] / "ci/pack-release-aars.py"


class ReleaseAarsTest(unittest.TestCase):
    def setUp(self):
        tmp = tempfile.TemporaryDirectory()
        self.addCleanup(tmp.cleanup)
        root = Path(tmp.name)
        self.artifacts = root / "artifacts"
        self.artifacts.mkdir()
        self.archive = root / "extra-libraries-1.zip"
        self.staging = root / "staging"
        self.group = self.staging / "dev/duma/android/hal"
        release = self.group / "plugin/1"
        release.mkdir(parents=True)
        (release / "plugin-1.pom").touch()
        (release / "plugin-1-stableRelease.aar").write_bytes(b"stable")
        (self.artifacts / "library_plugin-1.aar").write_bytes(b"stable")

    def pack(self):
        subprocess.run([sys.executable, str(SCRIPT), str(self.artifacts), str(self.staging),
                        str(self.archive)], check=True, capture_output=True)

    def test_only_omit_identical_published_aars(self):
        vendor = self.group / "vendor/sensor/1"
        vendor.mkdir(parents=True)
        (vendor / "sensor-1.pom").touch()
        (vendor / "sensor-1.aar").write_bytes(b"vendor")
        (self.artifacts / "library_sensor-1.aar").write_bytes(b"vendor")
        (self.artifacts / "plugin-1-stableRelease.aar").write_bytes(b"different")
        (self.artifacts / "plugin-1.apk").write_bytes(b"stable")
        self.pack()
        with ZipFile(self.archive) as bundle:
            self.assertEqual({name: bundle.read(name) for name in bundle.namelist()},
                             {"library_sensor-1.aar": b"vendor", "plugin-1-stableRelease.aar": b"different"})

    def test_no_empty_or_stale_archive_if_everything_is_in_maven(self):
        self.archive.write_bytes(b"old archive")
        self.pack()
        self.assertFalse(self.archive.exists())
        self.assertEqual((self.artifacts / "library_plugin-1.aar").read_bytes(), b"stable")

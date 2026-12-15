"""Tests the shell scripts against a fake `sreg` (no network, no registry)."""
import os
import subprocess
import tempfile
import unittest
from pathlib import Path

SCRIPTS = Path(__file__).resolve().parents[1]

FAKE_SREG = """#!/usr/bin/env bash
echo "$*" >> "$SREG_LOG"
case "$SREG_MODE" in
  ok) exit 0 ;;
  usage) echo "error: unexpected argument" >&2; exit 2 ;;
  fail) exit 1 ;;
esac
"""


def make_staging(root: Path):
    for group, artifact, version in [("dev/duma/android/hal", "core", "1.0.0"),
                                     ("dev/duma/android/hal/vendor", "sdk", "1.2.3")]:
        d = root / group / artifact / version
        d.mkdir(parents=True)
        (d / f"{artifact}-{version}.pom").write_text("<project/>")
        (d / f"{artifact}-{version}.pom.sha1").write_text("x")


class PublishMavenTest(unittest.TestCase):
    def setUp(self):
        self.tmp = tempfile.TemporaryDirectory()
        self.addCleanup(self.tmp.cleanup)
        t = Path(self.tmp.name)
        self.staging = t / "staging"
        make_staging(self.staging)
        self.sreg = t / "sreg"
        self.sreg.write_text(FAKE_SREG)
        self.sreg.chmod(0o755)
        self.log = t / "log"

    def run_script(self, mode, *args):
        env = dict(os.environ, SREG_MODE=mode, SREG_LOG=str(self.log), REGISTRY_TOKEN="p:s")
        return subprocess.run([str(SCRIPTS / "publish-maven.sh"), "--repo", str(self.staging), "--sreg", str(self.sreg),
                               "--auth", "token", *args], capture_output=True, text=True, env=env)

    def calls(self):
        return self.log.read_text().splitlines() if self.log.exists() else []

    def test_success_passes_skip_existing_to_sreg(self):
        r = self.run_script("ok", "--skip-existing")
        self.assertEqual(r.returncode, 0, r.stdout + r.stderr)
        self.assertEqual(len(self.calls()), 2)
        self.assertTrue(all("--skip-existing" in c for c in self.calls()))

    def test_usage_error_exit_2_fails_even_with_skip_existing(self):
        r = self.run_script("usage", "--skip-existing")
        self.assertEqual(r.returncode, 1, r.stdout + r.stderr)
        self.assertIn("failed", r.stdout)

    def test_exit_2_without_skip_existing_fails(self):
        self.assertEqual(self.run_script("usage").returncode, 1)

    def test_group_filter_is_exact(self):
        r = self.run_script("ok", "--group", "dev.duma.android.hal")
        self.assertEqual(r.returncode, 0, r.stdout + r.stderr)
        self.assertEqual(len(self.calls()), 1)
        self.assertIn("--coords dev.duma.android.hal:core", self.calls()[0])
        self.log.unlink()
        r = self.run_script("ok", "--group", "dev.duma.android.hal.vendor")
        self.assertEqual(len(self.calls()), 1)
        self.assertIn("dev.duma.android.hal.vendor:sdk", self.calls()[0])

    def test_group_filter_without_match_fails(self):
        self.assertEqual(self.run_script("ok", "--group", "dev.duma").returncode, 1)

    def test_dry_run_group_filter_does_not_call_sreg(self):
        r = self.run_script("ok", "--dry-run", "--group", "dev.duma.android.hal")
        self.assertEqual(r.returncode, 0)
        self.assertEqual(self.calls(), [])
        self.assertNotIn("vendor", r.stdout)


class CheckReleaseVersionTest(unittest.TestCase):
    def make_root(self, project, pkg_versions):
        t = Path(tempfile.mkdtemp())
        self.addCleanup(lambda: __import__("shutil").rmtree(t, ignore_errors=True))
        (t / "gradle.properties").write_text(f"projectVersion={project}\nprojectVersionCode=1\n")
        for name, (version, private) in pkg_versions.items():
            d = t / "clients/ts/packages" / name
            d.mkdir(parents=True)
            (d / "package.json").write_text(f'{{"name":"@x/{name}","version":"{version}"{",\"private\":true" if private else ""}}}')
        return t

    def run_check(self, root, tag):
        return subprocess.run([str(SCRIPTS / "check-release-version.sh"), "--root", str(root), "--tag", tag],
                              capture_output=True, text=True)

    def test_match(self):
        root = self.make_root("1.2.3", {"a": ("1.2.3", False), "ex": ("0.0.1", True)})
        self.assertEqual(self.run_check(root, "v1.2.3").returncode, 0)

    def test_unbumped_tag_fails(self):
        root = self.make_root("1.2.2", {"a": ("1.2.2", False)})
        self.assertEqual(self.run_check(root, "v1.2.3").returncode, 1)

    def test_npm_version_mismatch_fails(self):
        root = self.make_root("1.2.3", {"a": ("1.2.3", False), "b": ("1.2.2", False)})
        r = self.run_check(root, "v1.2.3")
        self.assertEqual(r.returncode, 1)
        self.assertIn("@x/b", r.stdout)


if __name__ == "__main__":
    unittest.main()

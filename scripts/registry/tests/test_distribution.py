"""Offline tests for plugin discovery, APK retries and generic registry verification."""
import hashlib
import json
import os
import subprocess
import sys
import tempfile
import unittest
from pathlib import Path
from unittest.mock import patch

SCRIPTS = Path(__file__).resolve().parents[1]
sys.path.insert(0, str(SCRIPTS))
import verify_registry as vr  # noqa: E402


class DistributionTest(unittest.TestCase):
    def setUp(self):
        tmp = tempfile.TemporaryDirectory()
        self.addCleanup(tmp.cleanup)
        self.root = Path(tmp.name)
        self.apks = self.root / "apks"
        self.apks.mkdir()
        self.app = self.apks / "example-expo-1.2.3.apk"
        self.app.write_bytes(b"app")
        (self.apks / "internal.aar").write_bytes(b"not an APK")

    def module(self, path, flag=None, kind="library"):
        with (self.root / "settings.gradle.kts").open("a") as settings:
            settings.write(f'include("{path}")\n')
        d = self.root.joinpath(*path[1:].split(":"))
        d.mkdir(parents=True)
        (d / "build.gradle.kts").write_text(f"plugins {{ alias(libs.plugins.android.{kind}) }}")
        if flag is not None:
            (d / "gradle.properties").write_text(f"publishLibrary={flag}\n")

    def test_defaults_opt_out_and_transport_exclusion(self):
        self.module(":plugins:demo:reader")
        self.module(":plugins:demo:bundle", kind="application")
        self.module(":plugins:demo:private", "false")
        self.module(":service:transport:transport-http", "true")
        self.module(":clients:android:client", "true")
        self.module(":service:internal")
        self.assertEqual([a for _, a, _ in vr.discover_repo(self.root, "1.2.3")], ["client", "reader"])
        self.assertEqual([a for _, a, _ in vr.discover_repo(self.root, "0.0.18")], ["client"])
        self.assertEqual(len(vr.discover_repo(self.root, "0.0.18", staging=True)), 2)

    def test_duplicate_maven_name(self):
        self.module(":plugins:one:printer")
        self.module(":plugins:two:printer")
        with self.assertRaisesRegex(ValueError, "duplicate Maven artifactId printer"):
            vr.discover_repo(self.root, "1.2.3")

    def test_staging_must_be_complete_and_exclude_transports(self):
        staging = self.root / "repo"
        args = ["check-staging", "--staging", str(staging)]
        gav = ("dev.duma.android.hal", "reader", "1.2.3")
        with patch.object(vr, "discover_repo", return_value=[gav]):
            self.assertEqual(vr.main(args, log=lambda _: None), 1)
            for name, expected in [("reader", 0), ("transport-http", 1)]:
                directory = staging / "dev/duma/android/hal" / name / "1.2.3"
                directory.mkdir(parents=True)
                (directory / f"{name}-1.2.3.pom").touch()
                self.assertEqual(vr.main(args, log=lambda _: None), expected)

    def test_generic_manifest(self):
        file = {"name": self.app.name, "size": 3, "sha256": hashlib.sha256(b"app").hexdigest()}
        def verify(files):
            data = {"name": "android-hal-service", "version": "1.2.3", "files": files}
            class Http:
                def get(self, url, auth):
                    assert url == "https://r/generic/android-hal-service/1.2.3" and not auth
                    return 200, json.dumps(data).encode()
            return vr.main(["generic", "--public", "https://r", "--version", "1.2.3",
                            "--apk-dir", str(self.apks)], http=Http(), log=lambda _: None)
        self.assertEqual(verify([file]), 0)
        for files in ([], [file, file], [dict(file, size=4)], [dict(file, sha256="bad")],
                      [file, dict(file, name="extra.apk")]):
            with self.subTest(files=files):
                self.assertEqual(verify(files), 1)

    def test_generic_dry_run_is_offline_and_excludes_aars(self):
        cmd = [SCRIPTS / "publish-apks.sh", "--dry-run", "1.2.3", self.apks]
        (self.apks / "bundle-1.2.3-development.apk").write_bytes(b"apk")
        result = subprocess.run(cmd, check=True, capture_output=True, text=True)
        self.assertIn("2 APKs", result.stdout)
        self.assertNotIn(".aar", result.stdout)
        (self.apks / "bad-1.2.2.apk").write_bytes(b"apk")
        self.assertNotEqual(subprocess.run(cmd, capture_output=True).returncode, 0)

    def test_tagged_publish_uses_oidc_then_checks_manifest_even_when_skipped(self):
        # Stub both CLI invocations so this test never requests a real token.
        for cmd in ("sreg", "python3"):
            script = self.root / cmd
            script.write_text('#!/bin/sh\necho "$0 $*" >> "$LOG"\n' +
                              ('exit 1\n' if cmd == 'python3' else 'exit 0\n'))
            script.chmod(0o755)
        log = self.root / "calls"
        env = dict(os.environ, LOG=str(log), REGISTRY_OIDC_PROJECT="hal",
                   PATH=str(self.root) + os.pathsep + os.environ["PATH"])
        cmd = [SCRIPTS / "publish-apks.sh", "1.2.3", self.apks]
        for ref in ("refs/heads/main", "refs/tags/v1.2.4", "refs/tags/v1.2.3"):
            env["GITHUB_REF"] = ref
            self.assertNotEqual(subprocess.run(cmd, env=env, capture_output=True).returncode, 0)
        publish, verify = log.read_text().splitlines()
        self.assertIn(f"generic publish android-hal-service 1.2.3 {self.app} --no-append --skip-existing "
                      "--oidc --oidc-project hal", publish)
        self.assertIn("verify_registry.py generic --auth oidc --version 1.2.3", verify)

    def test_github_retry_reuses_the_first_signed_apk_and_uploads_only_missing_files(self):
        tools = self.root / "build-tools/37.0.0"
        tools.mkdir(parents=True)
        signer = tools / "apksigner"
        signer.write_text('#!/bin/sh\necho "certificate SHA-256 digest: ${CERT:-same}"\n')
        signer.chmod(0o755)
        gh = self.root / "gh"
        gh.write_text("""#!/bin/bash
case "$2" in
  view) echo example-expo-1.2.3.apk ;;
  download) echo original > "${!#}/example-expo-1.2.3.apk" ;;
  upload) echo "$*" ;;
  *) exit 1 ;;
esac
""")
        gh.chmod(0o755)
        (self.apks / "bundle-1.2.3.apk").write_bytes(b"bundle")
        env = dict(os.environ, ANDROID_HOME=str(self.root), GITHUB_REF_NAME="v1.2.3",
                   PATH=str(self.root) + os.pathsep + os.environ["PATH"])
        result = subprocess.run([SCRIPTS.parent / "ci/upload-release-apks.sh", self.apks],
                                check=True, capture_output=True, text=True, env=env)
        self.assertEqual(self.app.read_text(), "original\n")
        self.assertEqual(result.stdout.strip(), f"release upload v1.2.3 {self.apks}/bundle-1.2.3.apk")

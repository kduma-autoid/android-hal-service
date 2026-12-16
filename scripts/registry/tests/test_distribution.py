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
import publish_apks  # noqa: E402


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
        tools = self.root / "build-tools/37.0.0"
        tools.mkdir(parents=True)
        aapt = tools / "aapt2"
        aapt.write_text("""#!/bin/sh
test "$1 $2" = 'dump packagename' || exit 2
case "${3##*/}" in
  example-*) echo dev.example.app ;;
  invalid-*) echo Bad/ID ;;
  *) echo dev.bundle.dymo ;;
esac
""")
        aapt.chmod(0o755)
        env = patch.dict(os.environ, ANDROID_HOME=str(self.root))
        env.start()
        self.addCleanup(env.stop)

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
            data = {"name": "android-hal/dev.example.app", "version": "1.2.3", "files": files}
            class Http:
                def get(self, url, auth):
                    assert url == "https://r/generic/android-hal%2Fdev.example.app/1.2.3" and not auth
                    return 200, json.dumps(data).encode()
            return vr.main(["generic", "--public", "https://r", "--version", "1.2.3",
                            "--apk-dir", str(self.apks)], http=Http(), log=lambda _: None)
        self.assertEqual(verify([file]), 0)
        for files in ([], [file, file], [dict(file, size=4)], [dict(file, sha256="bad")],
                      [file, dict(file, name="extra.apk")]):
            with self.subTest(files=files):
                self.assertEqual(verify(files), 1)

    def test_generic_dry_run_is_offline_and_excludes_aars(self):
        cmd = [sys.executable, "-I", SCRIPTS / "publish_apks.py", "--dry-run", "1.2.3", self.apks]
        (self.apks / "bundle-1.2.3-development.apk").write_bytes(b"apk")
        result = subprocess.run(cmd, check=True, capture_output=True, text=True)
        self.assertIn("android-hal/dev.example.app@1.2.3: example-expo-1.2.3.apk", result.stdout)
        self.assertIn("android-hal/dev.bundle.dymo@1.2.3: bundle-1.2.3-development.apk", result.stdout)
        self.assertNotIn(".aar", result.stdout)
        (self.apks / "bad-1.2.2.apk").write_bytes(b"apk")
        self.assertNotEqual(subprocess.run(cmd, capture_output=True).returncode, 0)

    def test_independent_applications_and_variants(self):
        stable = self.apks / "printer-1.2.3.apk"
        dev = self.apks / "printer-1.2.3-development.apk"
        for path in (stable, dev):
            path.write_bytes(b"bundle")
        packages = vr.apk_packages(self.apks, "1.2.3")
        with patch.object(vr, "apk_packages", return_value=packages), \
                patch.dict(os.environ, GITHUB_REF="refs/tags/v1.2.3", REGISTRY_OIDC_PROJECT="hal"), \
                patch.object(publish_apks.subprocess, "run") as run, patch.object(vr, "main", return_value=1) as verify:
            run.return_value.returncode = 0
            # A skipped version still needs verification. Its failure must reach the workflow.
            self.assertEqual(publish_apks.main(["1.2.3", str(self.apks)]), 1)
            verify.assert_called_once_with(["generic", "--auth", "oidc", "--version", "1.2.3",
                                            "--apk-dir", str(self.apks)])
            calls = [c.args[0] for c in run.call_args_list if c.args[0][0] == "sreg"]
            flags = ["--no-append", "--skip-existing", "--oidc", "--oidc-project", "hal"]
            self.assertCountEqual(calls, [
                ["sreg", "generic", "publish", "android-hal/dev.example.app", "1.2.3", self.app, *flags],
                ["sreg", "generic", "publish", "android-hal/dev.bundle.dymo", "1.2.3", dev, stable, *flags],
            ])

    def test_standalone_bundle_keeps_its_name_at_an_independent_version(self):
        standalone = self.root / "new-repo"
        standalone.mkdir()
        moved = standalone / "renamed-4.0.0.apk"
        moved.write_bytes(b"app")
        self.assertEqual(vr.apk_packages(standalone, "4.0.0"), {"android-hal/dev.bundle.dymo": [moved]})

    def test_validate_every_app_before_publishing(self):
        (self.apks / "invalid-1.2.3.apk").write_bytes(b"bad")
        for ref in ("refs/heads/main", "refs/tags/v1.2.4", "refs/tags/v1.2.3"):
            env = dict(os.environ, GITHUB_REF=ref, PATH=str(self.root))
            result = subprocess.run([sys.executable, "-I", SCRIPTS / "publish_apks.py", "1.2.3", self.apks],
                                    env=env, capture_output=True, text=True)
            self.assertEqual(result.returncode, 2)
            self.assertIn("invalid generic" if ref.endswith("1.2.3") else "matching release tag", result.stderr)
            self.assertEqual(result.stdout, "")

    def github_release(self, existing=""):
        tools = self.root / "build-tools/37.0.0"
        signer = tools / "apksigner"
        signer.write_text('#!/bin/sh\necho "certificate SHA-256 digest: ${CERT:-same}"\n')
        signer.chmod(0o755)
        gh = self.root / "gh"
        gh.write_text("""#!/bin/bash
case "$2" in
  view) echo "$EXISTING" ;;
  download) echo original > "${!#}/example-expo-1.2.3.apk" ;;
  upload) echo "$*" ;;
  *) exit 1 ;;
esac
""")
        gh.chmod(0o755)
        env = dict(os.environ, EXISTING=existing, GITHUB_REF_NAME="v1.2.3",
                   PATH=str(self.root) + os.pathsep + os.environ["PATH"])
        return subprocess.run([SCRIPTS.parent / "ci/upload-release-apks.sh", self.apks],
                                check=True, capture_output=True, text=True, env=env)

    def test_github_standalone_bundle_without_examples(self):
        self.app.unlink()
        (self.apks / "bundle-1.2.3.apk").write_bytes(b"bundle")
        result = self.github_release()
        self.assertEqual(result.stdout.strip(), f"release upload v1.2.3 {self.apks}/bundle-1.2.3.apk")

    def test_github_retry_reuses_the_first_signed_apk_and_uploads_only_missing_files(self):
        (self.apks / "bundle-1.2.3.apk").write_bytes(b"bundle")
        result = self.github_release(self.app.name)
        self.assertEqual(self.app.read_text(), "original\n")
        self.assertEqual(result.stdout.strip(), f"release upload v1.2.3 {self.apks}/bundle-1.2.3.apk")

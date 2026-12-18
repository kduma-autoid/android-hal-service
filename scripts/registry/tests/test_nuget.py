"""Offline tests for the staged and released .NET SDK."""
import contextlib
import io
import os
from pathlib import Path
import subprocess
import sys
import tempfile
import unittest
from unittest.mock import patch
import zipfile

sys.path.insert(0, str(Path(__file__).resolve().parents[1]))
import publish_nuget  # noqa: E402
import verify_registry as vr  # noqa: E402


class NugetTest(unittest.TestCase):
    def setUp(self):
        tmp = tempfile.TemporaryDirectory()
        self.addCleanup(tmp.cleanup)
        self.directory = Path(tmp.name)
        self.archive = self.directory / "KDuma.AutoId.Hal.Client.1.2.3.nupkg"
        self.pack()
        version = patch.object(vr, "read_project_version", return_value="1.2.3")
        version.start()
        self.addCleanup(version.stop)

    def pack(self, version="1.2.3"):
        with zipfile.ZipFile(self.archive, "w") as package:
            package.writestr("KDuma.AutoId.Hal.Client.nuspec", f"""
                <package xmlns="http://schemas.microsoft.com/packaging/2013/05/nuspec.xsd">
                  <metadata><id>KDuma.AutoId.Hal.Client</id><version>{version}</version></metadata>
                </package>""")

    def test_dry_run_no_network_and_matching_manifest_required(self):
        with patch.object(subprocess, "run") as run, patch.object(vr, "main") as verify, \
                contextlib.redirect_stderr(io.StringIO()):
            self.assertEqual(publish_nuget.main(["--dry-run", str(self.directory)]), 0)
            self.pack("0.0.1")
            with self.assertRaises(SystemExit):
                publish_nuget.main(["--dry-run", str(self.directory)])
            run.assert_not_called()
            verify.assert_not_called()

    def test_tag_guard_and_verification_on_skipped_package(self):
        with patch.dict(os.environ, GITHUB_REF="refs/heads/main", REGISTRY_OIDC_PROJECT="hal"), \
                patch.object(subprocess, "run", return_value=subprocess.CompletedProcess([], 0)) as run, \
                patch.object(vr, "main", return_value=1) as verify, contextlib.redirect_stderr(io.StringIO()):
            with self.assertRaises(SystemExit):
                publish_nuget.main([str(self.directory)])
            run.assert_not_called()
            os.environ["GITHUB_REF"] = "refs/tags/v1.2.3"
            self.assertEqual(publish_nuget.main([str(self.directory)]), 1)
            run.assert_called_once_with(["sreg", "nuget", "publish", "--archive", str(self.archive),
                                         "--skip-existing", "--oidc", "--oidc-project", "hal"])
            verify.assert_called_once_with(["nuget", "--auth", "oidc", "--version", "1.2.3",
                                            "--pack-dir", str(self.directory)])

    def test_flat_container_visibility_and_hash(self):
        base = "https://r/nuget/flat/kduma.autoid.hal.client"
        archive = self.archive.read_bytes()
        files = {base + "/index.json": b'{"versions":["1.2.3"]}'}
        url = base + "/1.2.3/kduma.autoid.hal.client.1.2.3.nupkg"

        class Http:
            def get(self, url, auth):
                assert not auth
                return (200, files[url]) if url in files else (404, b"")

        def verify():
            return vr.main(["nuget", "--public", "https://r", "--pack-dir", str(self.directory),
                            "--settle-timeout", "0"], http=Http(), log=lambda _: None)
        self.assertEqual(verify(), 1)
        files[url] = archive
        self.assertEqual(verify(), 0)
        files[base + "/index.json"] = b'{"versions":[]}'
        self.assertEqual(verify(), 1)
        files[base + "/index.json"] = b'{"versions":["1.2.3"]}'
        files[url] = b"changed"
        self.assertEqual(verify(), 1)

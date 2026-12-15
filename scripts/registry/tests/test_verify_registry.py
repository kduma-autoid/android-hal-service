import base64
import hashlib
import json
import sys
import tempfile
import unittest
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parents[1]))
import verify_registry as vr  # noqa: E402

POM_CORE = b"""<project xmlns="http://maven.apache.org/POM/4.0.0"><modelVersion>4.0.0</modelVersion>
<groupId>dev.duma.android.hal</groupId><artifactId>core</artifactId><version>1.0.0</version><packaging>aar</packaging>
<dependencies><dependency><groupId>dev.duma.android.hal</groupId><artifactId>routing</artifactId><version>1.0.0</version><scope>compile</scope></dependency>
<dependency><groupId>org.x</groupId><artifactId>ext</artifactId><version>2</version><scope>runtime</scope></dependency>
<dependency><groupId>junit</groupId><artifactId>junit</artifactId><version>4</version><scope>test</scope></dependency></dependencies></project>"""
POM_ROUTING = b"""<project xmlns="http://maven.apache.org/POM/4.0.0"><modelVersion>4.0.0</modelVersion>
<groupId>dev.duma.android.hal</groupId><artifactId>routing</artifactId><version>1.0.0</version></project>"""


class FakeHttp:
    def __init__(self, files):
        self.files, self.calls = files, []

    def get(self, url, auth=True):
        self.calls.append((url, auth))
        if url in self.files:
            return 200, self.files[url]
        return 404, b""


M = "https://r/maven/dev/duma/android/hal"
CORE = [("dev.duma.android.hal", "core", "1.0.0")]


def maven_files():
    return {
        f"{M}/core/1.0.0/core-1.0.0.pom": POM_CORE,
        f"{M}/core/1.0.0/core-1.0.0.aar.sha256": b"aa",
        f"{M}/routing/1.0.0/routing-1.0.0.pom": POM_ROUTING,
        f"{M}/routing/1.0.0/routing-1.0.0.jar.sha256": b"bb",
        "https://dl.google.com/dl/android/maven2/org/x/ext/2/ext-2.pom": b"<project/>",
    }


class MavenTest(unittest.TestCase):
    def run_check(self, files, artifacts, staging=None, external=True):
        errors = []
        v = vr.Verifier(FakeHttp(files), "https://r/maven", "https://r/npm", True, errors, lambda *_: None, external)
        v.check_maven(artifacts, staging)
        return errors

    def test_transitive_walk_ok(self):
        self.assertEqual(self.run_check(maven_files(), CORE), [])

    def test_missing_transitive_dependency(self):
        files = maven_files()
        del files[f"{M}/routing/1.0.0/routing-1.0.0.pom"]
        errors = self.run_check(files, CORE)
        self.assertTrue(any("routing" in e and "404" in e for e in errors), errors)

    def test_missing_external(self):
        files = maven_files()
        del files["https://dl.google.com/dl/android/maven2/org/x/ext/2/ext-2.pom"]
        self.assertTrue(self.run_check(files, CORE))
        self.assertEqual(self.run_check(files, CORE, external=False), [])

    def test_staging_hash_compare(self):
        with tempfile.TemporaryDirectory() as tmp:
            vdir = Path(tmp) / "dev/duma/android/hal/core/1.0.0"
            vdir.mkdir(parents=True)
            (vdir / "core-1.0.0.aar").write_bytes(b"payload")
            (vdir / "core-1.0.0.aar.sha1").write_text("ignored")
            files = maven_files()
            files[f"{M}/core/1.0.0/core-1.0.0.aar.sha256"] = (hashlib.sha256(b"payload").hexdigest() + "  x").encode()
            self.assertEqual(self.run_check(files, CORE, Path(tmp)), [])
            files[f"{M}/core/1.0.0/core-1.0.0.aar.sha256"] = b"00" * 32
            self.assertTrue(any("sha256 mismatch" in e for e in self.run_check(files, CORE, Path(tmp))))

    def test_discover_staging(self):
        with tempfile.TemporaryDirectory() as tmp:
            d = Path(tmp) / "dev/duma/android/hal/vendor/a/1.2"
            d.mkdir(parents=True)
            (d / "a-1.2.pom").write_text("<project/>")
            self.assertEqual(vr.discover_staging(Path(tmp)), [("dev.duma.android.hal.vendor", "a", "1.2")])

    def test_parent_rejected(self):
        files = maven_files()
        files[f"{M}/routing/1.0.0/routing-1.0.0.pom"] = POM_ROUTING.replace(b"<modelVersion>", b"<parent/><modelVersion>")
        self.assertTrue(any("effective" in e for e in self.run_check(files, [("dev.duma.android.hal", "routing", "1.0.0")])))


def integrity(data):
    return "sha256-" + base64.b64encode(hashlib.sha256(data).digest()).decode()


class NpmTest(unittest.TestCase):
    def setUp(self):
        self.tar = b"tarball-bytes"
        self.files = {
            "https://r/npm/@kduma-autoid/a": json.dumps({"versions": {"1.0.0": {
                "dist": {"tarball": "https://r/npm/@kduma-autoid/a/-/a-1.0.0.tgz", "integrity": integrity(self.tar)},
                "dependencies": {"@kduma-autoid/b": "^1.0.0", "left-pad": "1"}}}}).encode(),
            "https://r/npm/@kduma-autoid/b": json.dumps({"versions": {"1.2.0": {
                "dist": {"tarball": "https://r/b.tgz", "integrity": integrity(b"b")}}}}).encode(),
            "https://r/npm/@kduma-autoid/a/-/a-1.0.0.tgz": self.tar,
            "https://r/b.tgz": b"b",
        }

    def run_check(self, packages, pack_dir=None, http=None):
        errors = []
        v = vr.Verifier(http or FakeHttp(self.files), "https://r/maven", "https://r/npm", False, errors, lambda *_: None)
        v.check_npm(packages, pack_dir)
        return errors

    def test_ok_and_dependency_range(self):
        self.assertEqual(self.run_check([("@kduma-autoid/a", "1.0.0")]), [])

    def test_unsatisfied_range(self):
        doc = json.loads(self.files["https://r/npm/@kduma-autoid/a"])
        doc["versions"]["1.0.0"]["dependencies"]["@kduma-autoid/b"] = "^2.0.0"
        self.files["https://r/npm/@kduma-autoid/a"] = json.dumps(doc).encode()
        self.assertTrue(any("not satisfiable" in e for e in self.run_check([("@kduma-autoid/a", "1.0.0")])))

    def test_missing_version_and_integrity(self):
        self.assertTrue(self.run_check([("@kduma-autoid/a", "9.9.9")]))
        self.files["https://r/npm/@kduma-autoid/a/-/a-1.0.0.tgz"] = b"corrupt"
        self.assertTrue(any("dist.integrity" in e for e in self.run_check([("@kduma-autoid/a", "1.0.0")])))

    def test_pack_dir_comparison(self):
        with tempfile.TemporaryDirectory() as tmp:
            (Path(tmp) / "kduma-autoid-a-1.0.0.tgz").write_bytes(self.tar)
            self.assertEqual(self.run_check([("@kduma-autoid/a", "1.0.0")], Path(tmp)), [])
            (Path(tmp) / "kduma-autoid-a-1.0.0.tgz").write_bytes(b"other")
            self.assertTrue(any("differs" in e for e in self.run_check([("@kduma-autoid/a", "1.0.0")], Path(tmp))))

    def test_public_mode_sends_no_auth(self):
        http = FakeHttp(self.files)
        self.run_check([("@kduma-autoid/a", "1.0.0")], http=http)
        self.assertTrue(http.calls and all(auth is False for _, auth in http.calls))


class GroupFilterTest(unittest.TestCase):
    def test_list_group_filter_is_exact(self):
        with tempfile.TemporaryDirectory() as tmp:
            for g, a in (("dev/duma/android/hal", "core"), ("dev/duma/android/hal/vendor", "sdk")):
                d = Path(tmp) / g / a / "1.0"
                d.mkdir(parents=True)
                (d / f"{a}-1.0.pom").write_text("<project/>")
            lines = []
            vr.main(["list", "--staging", tmp, "--group", "dev.duma.android.hal"], log=lines.append)
            self.assertEqual(lines, ["dev.duma.android.hal:core:1.0"])


class SemverTest(unittest.TestCase):
    def test_ranges(self):
        cases = [("0.0.17", "0.0.17", True), ("0.0.18", "^0.0.17", False), ("0.1.5", "^0.1.0", True),
                 ("1.4.0", "^1.2.3", True), ("2.0.0", "^1.2.3", False), ("1.2.9", "~1.2.3", True),
                 ("1.3.0", "~1.2.3", False), ("1.0.0", ">=1.0.0", True), ("1.0.0-beta.1", "^1.0.0", False),
                 ("3.0.0", "*", True), ("1.2.3", "1.x", True), ("1.2.3", ">=1.0.0 <2.0.0", True)]
        for v, r, ok in cases:
            self.assertEqual(vr.satisfies(v, r), ok, (v, r))


if __name__ == "__main__":
    unittest.main()

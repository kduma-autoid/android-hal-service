import base64
import contextlib
import hashlib
import io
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

    def external_flags(self, status):
        files = maven_files()
        key = "https://dl.google.com/dl/android/maven2/org/x/ext/2/ext-2.pom"
        del files[key]
        errors = []

        class H(FakeHttp):
            def get(inner, url, auth=True):
                if "/org/x/ext/" in url:
                    return status, b""
                return FakeHttp.get(inner, url, auth)

        v = vr.Verifier(H(files), "https://r/maven", "https://r/npm", True, errors, lambda *_: None, True)
        v.check_maven(CORE, None)
        return [f for e, f in zip(errors, v.transient) if "external" in e]

    def test_external_network_error_5xx_and_rate_limit_are_transient(self):
        for status in (0, 500, 503, 429):
            self.assertEqual(self.external_flags(status), [True], status)

    def test_external_404_is_a_hard_failure(self):
        self.assertEqual(self.external_flags(404), [False])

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


JWT = "eyJhbGciOi.PAYLOAD.SIGNATURE"
ACTIONS_ENV = {"ACTIONS_ID_TOKEN_REQUEST_URL": "https://actions.test/token?api-version=2.0",
               "ACTIONS_ID_TOKEN_REQUEST_TOKEN": "req-secret", "GITHUB_ACTIONS": "true"}


class FakeClock:
    def __init__(self):
        self.t, self.sleeps = 0.0, []

    def now(self):
        return self.t

    def sleep(self, seconds):
        self.sleeps.append(seconds)
        self.t += seconds


class OidcDiagnosisTest(unittest.TestCase):
    def test_diagnosis_shows_claims_but_never_the_token_or_signature(self):
        def b64(d):
            return base64.urlsafe_b64encode(json.dumps(d).encode()).rstrip(b"=").decode()

        claims = {"repository": "o/r", "ref": "refs/heads/main", "workflow_ref": "o/r/.github/workflows/verify-registry.yml@refs/heads/main",
                  "aud": "https://registry.test", "event_name": "push", "sub": "SECRETISH", "actor": "someone"}
        jwt = f"{b64({'alg': 'RS256'})}.{b64(claims)}.SIGNATURE"
        env = {"ACTIONS_ID_TOKEN_REQUEST_URL": "https://a/t", "ACTIONS_ID_TOKEN_REQUEST_TOKEN": "req"}
        o = vr.OidcToken("https://registry.test", "proj", env=env, fetch=lambda u, h: json.dumps({"value": jwt}).encode())
        with contextlib.redirect_stderr(io.StringIO()):
            o.refresh()
        text = o.diagnose()
        for needle in ("o/r", "refs/heads/main", "verify-registry.yml", "https://registry.test", "push", "'proj'"):
            self.assertIn(needle, text)
        for secret in ("SIGNATURE", jwt, "SECRETISH", "someone", "req"):
            self.assertNotIn(secret, text)

    def test_no_token_yet_gives_unknown_claims(self):
        o = vr.OidcToken("https://registry.test", env={})
        self.assertEqual(o.claims(), {})
        self.assertIn("repository=?", o.diagnose())


class OidcTest(unittest.TestCase):
    def setUp(self):
        stack = contextlib.ExitStack()
        stack.enter_context(contextlib.redirect_stderr(io.StringIO()))  # ::add-mask:: lines
        self.addCleanup(stack.close)

    def make(self, env=None, **kw):
        self.fetched, self.clock = [], FakeClock()
        counter = iter(range(100))

        def fetch(url, headers):
            self.fetched.append((url, headers))
            return json.dumps({"value": f"{JWT}{next(counter)}"}).encode()

        return vr.OidcToken("https://registry.test/", env=dict(ACTIONS_ENV, **(env or {})), fetch=fetch, clock=self.clock.now, **kw)

    def test_request_and_token_format(self):
        o = self.make()
        self.assertEqual(o.token(), f"_:gh.{JWT}0")
        url, headers = self.fetched[0]
        self.assertEqual(url, "https://actions.test/token?api-version=2.0&audience=https%3A%2F%2Fregistry.test")  # no trailing slash
        self.assertEqual(headers, {"Authorization": "bearer req-secret"})

    def test_project_prefix(self):
        self.assertTrue(self.make(project="ci-hal").token().startswith("ci-hal:gh."))

    def test_refresh_after_four_minutes_only(self):
        o = self.make()
        first = o.token()
        self.clock.t = 239
        self.assertEqual(o.token(), first)
        self.clock.t = 241
        self.assertNotEqual(o.token(), first)
        self.assertEqual(len(self.fetched), 2)

    def test_jwt_is_masked_on_stderr_not_stdout(self):
        out, err = io.StringIO(), io.StringIO()
        with contextlib.redirect_stdout(out), contextlib.redirect_stderr(err):
            self.make().token()
        self.assertEqual(out.getvalue(), "")
        self.assertIn(f"::add-mask::{JWT}0", err.getvalue())

    def test_available(self):
        self.assertTrue(vr.OidcToken.available(ACTIONS_ENV))
        self.assertFalse(vr.OidcToken.available({"ACTIONS_ID_TOKEN_REQUEST_URL": "x"}))


class HttpOidcTest(unittest.TestCase):
    def test_401_refreshes_once_and_retries(self):
        o = OidcStub()
        h = vr.Http(oidc=o)
        sent = []

        def send(url, headers):
            sent.append(headers.get("Authorization"))
            return (401, b"") if headers["Authorization"] == "Bearer t1" else (200, b"ok")

        h._send = send
        self.assertEqual(h.get("https://r/x"), (200, b"ok"))
        self.assertEqual(sent, ["Bearer t1", "Bearer t2"])

    def test_second_401_is_returned_not_looped(self):
        h = vr.Http(oidc=OidcStub())
        h._send = lambda url, headers: (401, b"")
        self.assertEqual(h.get("https://r/x")[0], 401)

    def test_persistent_401_prints_diagnosis_once(self):
        msgs = []
        h = vr.Http(oidc=OidcStub(), diag=msgs.append)
        h._send = lambda url, headers: (401, b"")
        h.get("https://r/x")
        h.get("https://r/y")
        self.assertEqual(msgs, ["diagnosis"])

    def test_anonymous_requests_never_ask_for_a_token(self):
        o = OidcStub()
        h = vr.Http(oidc=o)
        h._send = lambda url, headers: (200, b"") if "Authorization" not in headers else (500, b"")
        self.assertEqual(h.get("https://ext/x", auth=False)[0], 200)
        self.assertEqual(o.issued, 0)


class OidcStub:
    def __init__(self):
        self.issued = 0

    def token(self):
        if not self.issued:
            self.issued = 1
        return f"t{self.issued}"

    def refresh(self):
        self.issued += 1
        return f"t{self.issued}"

    def diagnose(self):
        return "diagnosis"


class MainAuthTest(unittest.TestCase):
    def run_main(self, argv, env, files=None, http=None):
        lines, err = [], io.StringIO()
        with contextlib.redirect_stderr(err):
            rc = vr.main(argv, http=http or FakeHttp(files or {}), log=lines.append, env=env,
                         sleep=lambda s: None)
        return rc, lines, err.getvalue()

    def parse(self, *argv, token=None):
        a = vr.build_parser().parse_args(["maven", *argv])
        a.token = token
        return a

    def test_auto_selection(self):
        self.assertEqual(vr.select_auth(self.parse(token="p:s"), ACTIONS_ENV), "token")
        self.assertEqual(vr.select_auth(self.parse(), ACTIONS_ENV), "oidc")
        self.assertIsNone(vr.select_auth(self.parse(), {}))
        self.assertEqual(vr.select_auth(self.parse("--auth", "oidc", token="p:s"), ACTIONS_ENV), "oidc")
        self.assertEqual(vr.select_auth(self.parse("--auth", "token", token="p:s"), ACTIONS_ENV), "token")
        self.assertIsNone(vr.select_auth(self.parse("--auth", "token"), ACTIONS_ENV))
        self.assertIsNone(vr.select_auth(self.parse("--auth", "oidc", token="p:s"), {}))

    def test_no_credentials_is_usage_error(self):
        rc, _, err = self.run_main(["maven", "--token", "", "--staging", "/nonexistent"], {})
        self.assertEqual(rc, 2)
        self.assertIn("no credentials", err)

    def test_token_subcommand_prints_only_the_token(self):
        oidc_fetch = lambda url, headers: json.dumps({"value": JWT}).encode()  # noqa: E731
        orig = vr.OidcToken._fetch_http
        vr.OidcToken._fetch_http = lambda self, url, headers: oidc_fetch(url, headers)
        try:
            rc, lines, err = self.run_main(["token", "--auth", "oidc", "--registry", "https://registry.test/"], ACTIONS_ENV)
        finally:
            vr.OidcToken._fetch_http = orig
        self.assertEqual((rc, lines), (0, [f"_:gh.{JWT}"]))
        self.assertIn("::add-mask::", err)


class SettleTest(unittest.TestCase):
    """Whole-run behaviour with a registry that shows the packages late (propagation) or with other content."""

    def setUp(self):
        self.clock = FakeClock()
        self.tmp = tempfile.TemporaryDirectory()
        self.addCleanup(self.tmp.cleanup)
        vdir = Path(self.tmp.name) / "dev/duma/android/hal/routing/1.0.0"
        vdir.mkdir(parents=True)
        (vdir / "routing-1.0.0.pom").write_bytes(POM_ROUTING)
        (vdir / "routing-1.0.0.jar").write_bytes(b"payload")
        self.files = {
            f"{M}/routing/1.0.0/routing-1.0.0.pom": POM_ROUTING,
            f"{M}/routing/1.0.0/routing-1.0.0.pom.sha256": hashlib.sha256(POM_ROUTING).hexdigest().encode(),
            f"{M}/routing/1.0.0/routing-1.0.0.jar.sha256": hashlib.sha256(b"payload").hexdigest().encode(),
        }

    def run_main(self, http, *extra):
        lines = []
        rc = vr.main(["maven", "--token", "p:s", "--registry", "https://r", "--staging", self.tmp.name, *extra],
                     http=http, log=lines.append, sleep=self.clock.sleep, monotonic=self.clock.now, env={})
        return rc, lines

    def lagging(self, visible_after_polls):
        files, polls = self.files, {"n": 0}

        class H:
            calls = 0

            def get(inner, url, auth=True):
                if url.endswith("routing-1.0.0.pom"):
                    polls["n"] += 1
                if polls["n"] <= visible_after_polls:
                    return 404, b""
                return (200, files[url]) if url in files else (404, b"")
        return H()

    def test_waits_until_visible(self):
        rc, lines = self.run_main(self.lagging(3))
        self.assertEqual(rc, 0, lines)
        self.assertEqual(self.clock.sleeps, [15, 15, 15])
        self.assertEqual(sum("waiting 15s" in line for line in lines), 3)
        self.assertFalse(any(line.startswith("FAIL") for line in lines))  # intermediate failures are not printed

    def test_timeout_fails_with_the_problem_listed(self):
        rc, lines = self.run_main(self.lagging(10**6))
        self.assertEqual(rc, 1)
        self.assertEqual(self.clock.t, 180)
        self.assertTrue(any(line.startswith("FAIL") and "404" in line for line in lines))

    def test_settle_timeout_zero_does_not_wait(self):
        rc, _ = self.run_main(self.lagging(10**6), "--settle-timeout", "0")
        self.assertEqual(rc, 1)
        self.assertEqual(self.clock.sleeps, [])

    def test_sha_mismatch_fails_immediately(self):
        self.files[f"{M}/routing/1.0.0/routing-1.0.0.jar.sha256"] = b"00" * 32
        rc, lines = self.run_main(self.lagging(0))
        self.assertEqual(rc, 1)
        self.assertEqual(self.clock.sleeps, [])
        self.assertTrue(any("sha256 mismatch" in line for line in lines))

    def test_mismatch_mixed_with_missing_does_not_wait(self):
        self.files[f"{M}/routing/1.0.0/routing-1.0.0.jar.sha256"] = b"00" * 32
        del self.files[f"{M}/routing/1.0.0/routing-1.0.0.pom.sha256"]
        rc, _ = self.run_main(self.lagging(0))
        self.assertEqual(rc, 1)
        self.assertEqual(self.clock.sleeps, [])

    def test_npm_version_missing_is_waited_for_and_integrity_mismatch_is_not(self):
        data = b"tarball"
        integrity = "sha256-" + base64.b64encode(hashlib.sha256(data).digest()).decode()
        ws = Path(self.tmp.name) / "ws" / "packages" / "a"
        ws.mkdir(parents=True)
        (ws / "package.json").write_text(json.dumps({"name": "@kduma-autoid/a", "version": "1.0.0"}))
        state = {"polls": 0, "integrity": integrity}

        class H:
            def get(inner, url, auth=True):
                if url == "https://r/npm/@kduma-autoid/a":
                    state["polls"] += 1
                    versions = {} if state["polls"] <= 2 else {"1.0.0": {"dist": {"tarball": "https://r/t.tgz", "integrity": state["integrity"]}}}
                    return 200, json.dumps({"versions": versions}).encode()
                return (200, data) if url == "https://r/t.tgz" else (404, b"")

        def run():
            self.clock = FakeClock()
            return vr.main(["npm", "--token", "p:s", "--registry", "https://r", "--workspace", str(Path(self.tmp.name) / "ws")],
                           http=H(), log=lambda *_: None, sleep=self.clock.sleep, monotonic=self.clock.now, env={})

        self.assertEqual(run(), 0)
        self.assertEqual(self.clock.sleeps, [15, 15])
        state["integrity"], state["polls"] = "sha256-AAAA", 5
        self.assertEqual(run(), 1)
        self.assertEqual(self.clock.sleeps, [])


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

import base64
import hashlib
import json
import re
import sys
import tempfile
import unittest
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parents[1]))
import migrate as mg  # noqa: E402

ORG, REPO = "kduma-autoid", "android-hal-service"
SRC_MAVEN = f"https://maven.pkg.github.com/{ORG}/{REPO}"
SRC_NPM = "https://npm.pkg.github.com"
REG = "https://reg.test"

POM_TMPL = ("<project xmlns='http://maven.apache.org/POM/4.0.0'><modelVersion>4.0.0</modelVersion>"
            "<groupId>{g}</groupId><artifactId>{a}</artifactId><version>{v}</version><packaging>{p}</packaging></project>")


def sha1(b):
    return hashlib.sha1(b).hexdigest()


def sha256(b):
    return hashlib.sha256(b).hexdigest()


class FakeGh:
    def __init__(self, packages, versions):
        self.packages, self.versions, self.calls = packages, versions, []

    def api(self, path, paginate=False):
        self.calls.append(path)
        if "/packages?package_type=" in path:
            return self.packages[path.split("package_type=")[1].split("&")[0]]
        eco, rest = path.split("/packages/")[1].split("/", 1)
        name = rest.split("/versions")[0]
        return [{"name": v} for v in self.versions[(eco, name.replace("%2F", "/"))]]

    def token(self):
        return "ghp_fake"

    def login(self):
        return "owner"


class FakeWorld:
    """Source (GitHub Packages) files, plus the target registry state mutated by FakeSreg."""

    def __init__(self):
        self.source: dict[str, bytes] = {}
        self.registry_maven: dict[str, str] = {}      # "g/path/a/v/file" -> sha256
        self.registry_npm: dict[str, dict] = {}        # name -> {"versions": {v: {integrity, tag}}}
        self.maven_meta: dict[str, set] = {}           # "g/path/a" -> versions
        self.requests: list[tuple[str, dict]] = []
        self.deny_target = False
        self.clock = None            # FakeClock: with `lag`, a publish becomes visible `lag` seconds later
        self.lag = 0
        self.visible_at = 0.0
        self.expired_tokens: set = set()  # pull tokens answered with 401

    # -- HTTP
    def get(self, url, headers=None):
        self.requests.append((url, headers or {}))
        if url.startswith(REG):
            if self.deny_target:
                return 403, b""
            if (headers or {}).get("Authorization", "")[7:] in self.expired_tokens:
                return 401, b""
            if self.clock and self.clock.t < self.visible_at:
                return 404, b""
            return self._target(url[len(REG):])
        return (200, self.source[url]) if url in self.source else (404, b"")

    def _target(self, path):
        if path.startswith("/maven/") and path.endswith(".sha256"):
            sha = self.registry_maven.get(path[len("/maven/"):-len(".sha256")])
            return (200, (sha + "\n").encode()) if sha else (404, b"")
        if path.startswith("/maven/") and path.endswith("/maven-metadata.xml"):
            key = path[len("/maven/"):-len("/maven-metadata.xml")]
            if key not in self.maven_meta:
                return 404, b""
            body = "<metadata><versioning><versions>" + "".join(f"<version>{v}</version>" for v in self.maven_meta[key]) + "</versions></versioning></metadata>"
            return 200, body.encode()
        if path.startswith("/npm/"):
            name = path[len("/npm/"):]
            if name.startswith("-/"):
                return 404, b""
            if "/-/" in name:
                pkg_name, _, file = name.partition("/-/")
                version = file[len("x-"):-len(".tgz")]
                entry = self.registry_npm.get(pkg_name, {"versions": {}})["versions"].get(version)
                return (200, entry["data"]) if entry else (404, b"")
            pkg = self.registry_npm.get(name)
            if pkg is None:
                return 404, b""
            tags = mg.simulate_dist_tags({v: i["tag"] for v, i in pkg["versions"].items()})
            doc = {"name": name, "dist-tags": tags, "versions": {
                v: {"dist": {"integrity": i["integrity"], "tarball": f"{REG}/npm/{name}/-/x-{v}.tgz"}} for v, i in pkg["versions"].items()}}
            return 200, json.dumps(doc).encode()
        return 404, b""


class FakeSreg:
    def __init__(self, world, fail_keys=()):
        self.world, self.calls, self.fail_keys = world, [], fail_keys
        self.rejected_tokens: set = set()
        self.tokens, self.logins = [], []  # token per run() call; arguments of every login()
        self.login_tokens = iter(f"tok-{n}" for n in range(1000))

    max_session = None  # a session naming more scopes than this is refused like a too long approval URL

    def login(self, publish=None):
        self.logins.append(list(publish) if publish is not None else None)
        if publish and self.max_session is not None and len(publish) > self.max_session:
            raise mg.LoginSessionError("`sreg login` could not create the approval session: 400 invalid_request")
        return next(self.login_tokens)

    def run(self, args, token=None):
        self.calls.append(args)
        self.tokens.append(token)
        if self.world.clock and self.world.lag:
            self.world.visible_at = self.world.clock.t + self.world.lag
        if token in self.rejected_tokens:
            return 1, f"error: HTTP 401 unauthorized (token {token} expired)"
        if args[:2] == ["maven", "publish"]:
            d = Path(args[args.index("--from-dir") + 1])
            coords, version = args[args.index("--coords") + 1], args[args.index("--version") + 1]
            group, artifact = coords.split(":")
            base = f"{group.replace('.', '/')}/{artifact}/{version}"
            files = [f for f in (d / base).iterdir()]
            assert not any(f.suffix in (".sha1", ".md5", ".sha256", ".sha512") for f in files), "checksum files must not be uploaded"
            if coords in self.fail_keys:
                return 1, "network down"
            if f"{base}/{artifact}-{version}.pom" in self.world.registry_maven:
                return 2, "version already published"
            for f in files:
                self.world.registry_maven[f"{base}/{f.name}"] = sha256(f.read_bytes())
            self.world.maven_meta.setdefault(f"{group.replace('.', '/')}/{artifact}", set()).add(version)
            return 0, "published"
        if args[:2] == ["npm", "publish"]:
            archive = Path(args[args.index("--archive") + 1])
            data = archive.read_bytes()
            m = re.match(r"^kduma-autoid-(.+?)-(\d+\.\d+\.\d+.*)\.tgz$", archive.name)
            name, version = "@kduma-autoid/" + m.group(1), m.group(2)
            tag = args[args.index("--tag") + 1] if "--tag" in args else ("next" if mg.is_prerelease(version) else "latest")
            pkg = self.world.registry_npm.setdefault(name, {"versions": {}})
            if version in pkg["versions"]:
                return 2, "version already published"
            pkg["versions"][version] = {"integrity": mg.npm_integrity(sha256(data)), "tag": tag, "data": data}
            return 0, "published"
        raise AssertionError(args)


def build_world():
    w = FakeWorld()

    def maven(group, artifact, version, packaging, extra=None):
        base = f"{SRC_MAVEN}/{group.replace('.', '/')}/{artifact}/{version}/{artifact}-{version}"
        files = {".pom": POM_TMPL.format(g=group, a=artifact, v=version, p=packaging).encode()}
        files[f".{packaging}"] = f"{artifact}-{version}-bin".encode()
        files.update(extra or {})
        for suffix, data in files.items():
            w.source[base + suffix] = data
            w.source[base + suffix + ".sha1"] = (sha1(data) + "\n").encode()

    module = json.dumps({"variants": [{"files": [{"name": "x", "url": "hal-contract-0.0.17-sources.jar"}]}]}).encode()
    maven("dev.duma.android.hal", "hal-contract", "0.0.16", "aar")
    maven("dev.duma.android.hal", "hal-contract", "0.0.17", "aar", {".module": module, "-sources.jar": b"src"})
    maven("dev.duma.android.hal.vendor", "sunmi-customer-api", "1.3.48", "aar")

    tars = {}
    for v in ("0.0.16", "0.0.17", "0.1.0-beta.1"):
        data = f"tgz-{v}".encode()
        tars[v] = data
        w.source[f"{SRC_NPM}/download/@kduma-autoid/hal-client/{v}/h"] = data
    versions = {v: {"dist": {"tarball": f"{SRC_NPM}/download/@kduma-autoid/hal-client/{v}/h",
                             "integrity": "sha512-" + base64.b64encode(hashlib.sha512(d).digest()).decode()}}
                for v, d in tars.items()}
    w.source[f"{SRC_NPM}/@kduma-autoid/hal-client"] = json.dumps({
        "name": "@kduma-autoid/hal-client", "versions": versions,
        "dist-tags": {"latest": "0.0.17", "beta": "0.1.0-beta.1"},
        "time": {v: "2025-01-01T00:00:00Z" for v in tars}}).encode()
    gh = FakeGh(
        {"maven": [{"name": "dev.duma.android.hal.hal-contract", "repository": {"full_name": f"{ORG}/{REPO}"}},
                   {"name": "dev.duma.android.hal.vendor.sunmi-customer-api", "repository": {"full_name": f"{ORG}/{REPO}"}},
                   {"name": "other.thing", "repository": {"full_name": f"{ORG}/other"}}],
         "npm": [{"name": "hal-client", "repository": {"full_name": f"{ORG}/{REPO}"}}]},
        {("maven", "dev.duma.android.hal.hal-contract"): ["0.0.17", "0.0.16"],
         ("maven", "dev.duma.android.hal.vendor.sunmi-customer-api"): ["1.3.48"],
         ("npm", "hal-client"): ["0.0.16", "0.0.17", "0.1.0-beta.1"]})
    return w, gh


class FakeClock:
    def __init__(self):
        self.t, self.sleeps = 0.0, []

    def sleep(self, seconds):
        self.sleeps.append(seconds)
        self.t += seconds

    def now(self):
        return self.t


class Base(unittest.TestCase):
    def setUp(self):
        self.tmp = tempfile.TemporaryDirectory()
        self.addCleanup(self.tmp.cleanup)
        self.world, self.gh = build_world()
        self.logs: list[str] = []
        self.sreg = FakeSreg(self.world)
        self.cfg = mg.Config(workdir=Path(self.tmp.name), registry=REG, token="proj:secret", log=self.logs.append)
        self.clock = FakeClock()
        self.m = mg.Migrator(self.cfg, self.gh, self.world, self.sreg, sleep=self.clock.sleep, monotonic=self.clock.now)

    def prepare(self):
        self.m.inventory()
        self.m.download()
        return self.m.manifest()


class PipelineTest(Base):
    def test_inventory_filters_other_repositories(self):
        inv = self.m.inventory()
        self.assertEqual([p["name"] for p in inv["maven"]], ["dev.duma.android.hal.hal-contract", "dev.duma.android.hal.vendor.sunmi-customer-api"])
        self.assertEqual([v["version"] for v in inv["maven"][0]["versions"]], ["0.0.16", "0.0.17"])
        self.assertTrue(any("other.thing" in w for w in inv["warnings"]))

    def test_download_and_manifest(self):
        m = self.prepare()
        keys = {u["key"]: u for u in m["maven"]}
        contract = keys["maven:dev.duma.android.hal:hal-contract:0.0.17"]
        self.assertEqual(sorted(f["name"] for f in contract["files"]),
                         ["hal-contract-0.0.17-sources.jar", "hal-contract-0.0.17.aar", "hal-contract-0.0.17.module", "hal-contract-0.0.17.pom"])
        self.assertTrue(all(f["source_sha1_ok"] for f in contract["files"] if f["name"].endswith(".pom")))
        self.assertIn("maven:dev.duma.android.hal.vendor:sunmi-customer-api:1.3.48", keys)
        self.assertEqual(len(m["npm"]), 3)
        self.assertEqual(m["npm_dist_tags"]["@kduma-autoid/hal-client"], {"latest": "0.0.17", "beta": "0.1.0-beta.1"})
        self.assertEqual(m["problems"], [])

    def test_download_is_resumable(self):
        self.prepare()
        before = len(self.world.requests)
        self.m.download()
        tarball_gets = [u for u, _ in self.world.requests[before:] if "/download/" in u]
        self.assertEqual(tarball_gets, [])

    def test_source_checksum_mismatch_is_reported(self):
        pom_url = f"{SRC_MAVEN}/dev/duma/android/hal/hal-contract/0.0.16/hal-contract-0.0.16.pom"
        self.world.source[pom_url + ".sha1"] = b"0" * 40
        self.m.inventory()
        state = self.m.download()
        self.assertTrue(any("does not match the .sha1" in p for p in state["problems"]))

    def test_plan_all_new_then_import_then_verify(self):
        self.prepare()
        rows = self.m.plan()
        self.assertEqual({r["status"] for r in rows}, {"new"})
        stats = self.m.import_()
        self.assertEqual(stats, {"published": 6})
        self.assertEqual(self.m.verify(deep=True)["problems"], [])
        self.assertEqual(self.world.registry_npm["@kduma-autoid/hal-client"]["versions"]["0.1.0-beta.1"]["tag"], "beta")

    def test_npm_ascending_order_and_tags(self):
        self.prepare()
        self.m.import_()
        npm_calls = [c for c in self.sreg.calls if c[0] == "npm"]
        order = [Path(c[c.index("--archive") + 1]).name for c in npm_calls]
        self.assertEqual(order, ["kduma-autoid-hal-client-0.0.16.tgz", "kduma-autoid-hal-client-0.0.17.tgz", "kduma-autoid-hal-client-0.1.0-beta.1.tgz"])
        tags = [c[c.index("--tag") + 1] if "--tag" in c else None for c in npm_calls]
        self.assertEqual(tags, [None, "latest", "beta"])

    def test_import_is_idempotent(self):
        self.prepare()
        self.m.import_()
        calls = len(self.sreg.calls)
        self.assertEqual(self.m.import_(), {"already-done": 6})
        (Path(self.tmp.name) / "state.json").unlink()  # state lost: content comparison prevents republishing
        self.m._packuments.clear()
        stats = self.m.import_()
        self.assertEqual(stats, {"identical": 6})
        self.assertEqual(len(self.sreg.calls), calls)

    def test_conflict_is_never_overwritten(self):
        self.prepare()
        self.world.registry_maven["dev/duma/android/hal/hal-contract/0.0.16/hal-contract-0.0.16.pom"] = "ab" * 32
        rows = self.m.plan()
        conflict = [r for r in rows if r["status"] == "conflict"]
        self.assertEqual([r["key"] for r in conflict], ["maven:dev.duma.android.hal:hal-contract:0.0.16"])
        stats = self.m.import_()
        self.assertEqual(stats["conflict"], 1)
        self.assertEqual(stats["published"], 5)
        self.assertFalse(any("0.0.16" in " ".join(c) and c[0] == "maven" for c in self.sreg.calls))
        self.assertEqual(self.world.registry_maven["dev/duma/android/hal/hal-contract/0.0.16/hal-contract-0.0.16.pom"], "ab" * 32)

    def test_npm_conflict(self):
        self.prepare()
        self.world.registry_npm["@kduma-autoid/hal-client"] = {"versions": {"0.0.17": {"integrity": "sha256-AAAA", "tag": "latest"}}}
        rows = {r["key"]: r for r in self.m.plan()}
        self.assertEqual(rows["npm:@kduma-autoid/hal-client@0.0.17"]["status"], "conflict")
        stats = self.m.import_()
        self.assertEqual(stats["conflict"], 1)

    def test_race_exit_code_2_compares_content(self):
        self.prepare()
        real = self.sreg.run

        def racing(args, token=None):
            if args[0] == "maven" and "0.0.16" in args:
                # somebody published different content between our check and our publish
                self.world.registry_maven["dev/duma/android/hal/hal-contract/0.0.16/hal-contract-0.0.16.pom"] = "cd" * 32
            return real(args)

        self.sreg.run = racing
        stats = self.m.import_(skip_existing=True)
        self.assertEqual(stats["conflict"], 1)
        self.assertTrue(all("--skip-existing" in c for c in self.sreg.calls))

    def test_dry_run_does_not_call_sreg_or_write_state(self):
        self.prepare()
        stats = self.m.import_(dry_run=True)
        self.assertEqual(stats, {"would-publish": 6})
        self.assertEqual(self.sreg.calls, [])
        self.assertFalse((Path(self.tmp.name) / "state.json").exists())

    def test_failed_publish_is_recorded_and_retried(self):
        self.prepare()
        self.sreg.fail_keys = ("dev.duma.android.hal.vendor:sunmi-customer-api",)
        stats = self.m.import_()
        self.assertEqual(stats["failed"], 1)
        self.sreg.fail_keys = ()
        self.assertEqual(self.m.import_()["published"], 1)

    def test_verify_detects_tampering_and_tag_drift(self):
        self.prepare()
        self.m.import_()
        self.world.registry_maven["dev/duma/android/hal/hal-contract/0.0.17/hal-contract-0.0.17.aar"] = "00" * 32
        self.world.registry_npm["@kduma-autoid/hal-client"]["versions"]["0.1.0-beta.1"]["tag"] = "next"
        problems = self.m.verify()["problems"]
        self.assertTrue(any("aar sha256 differs" in p for p in problems))
        self.assertTrue(any("dist-tag beta" in p for p in problems))

    def test_verify_detects_missing_version(self):
        self.prepare()
        self.m.import_()
        del self.world.registry_npm["@kduma-autoid/hal-client"]["versions"]["0.0.16"]
        self.assertTrue(any("0.0.16" in p and "missing" in p for p in self.m.verify()["problems"]))

    def test_report(self):
        self.prepare()
        self.m.import_()
        self.m.verify()
        text = self.m.report()
        self.assertIn("# Raport migracji", text)
        self.assertIn("| published | 6 |", text)
        self.assertIn("`dev.duma.android.hal.vendor:sunmi-customer-api`", text)

    def test_auth_failure_is_fatal(self):
        self.prepare()
        self.world.deny_target = True
        with self.assertRaises(mg.MigrationError):
            self.m.plan()


class IntegrityTest(Base):
    POM16 = f"{SRC_MAVEN}/dev/duma/android/hal/hal-contract/0.0.16/hal-contract-0.0.16.pom"
    TGZ16 = f"{SRC_NPM}/download/@kduma-autoid/hal-client/0.0.16/h"

    def work(self, *parts):
        return Path(self.tmp.name).joinpath(*parts)

    def test_maven_checksum_failure_is_quarantined_and_refused(self):
        good_sha1 = self.world.source[self.POM16 + ".sha1"]
        self.world.source[self.POM16 + ".sha1"] = b"0" * 40
        m = self.prepare()
        pom = self.work("maven/dev/duma/android/hal/hal-contract/0.0.16/hal-contract-0.0.16.pom")
        self.assertFalse(pom.exists())
        self.assertTrue(self.work("quarantine/maven/dev/duma/android/hal/hal-contract/0.0.16/hal-contract-0.0.16.pom").exists())
        unit = next(u for u in m["maven"] if u["version"] == "0.0.16")
        self.assertEqual(unit["integrity_failed"], ["hal-contract-0.0.16.pom"])
        self.assertEqual(unit["files"], [])
        rows = {r["key"]: r for r in self.m.plan()}
        self.assertEqual(rows[unit["key"]]["status"], "integrity_failed")
        stats = self.m.import_()
        self.assertEqual(stats["integrity_failed"], 1)
        self.assertEqual(stats["published"], 5)
        self.assertFalse(any(c[0] == "maven" and "0.0.16" in c for c in self.sreg.calls))
        self.assertEqual(self.m._state()["units"][unit["key"]]["status"], "integrity_failed")
        self.assertIn("integrity_failed", self.m.report())
        self.assertTrue(any("0.0.16" in p and "integrity" in p for p in self.m.verify()["problems"]))
        # source fixed: the next download re-fetches and the unit becomes publishable again
        self.world.source[self.POM16 + ".sha1"] = good_sha1
        self.m.download()
        m2 = self.m.manifest()
        self.assertEqual(next(u for u in m2["maven"] if u["version"] == "0.0.16")["integrity_failed"], [])
        self.assertEqual(self.m.import_()["published"], 1)

    def test_bad_cached_file_is_refetched(self):
        self.prepare()
        pom = self.work("maven/dev/duma/android/hal/hal-contract/0.0.16/hal-contract-0.0.16.pom")
        pom.write_bytes(b"corrupted on disk")
        self.m.download()
        self.assertEqual(pom.read_bytes(), self.world.source[self.POM16])
        self.assertTrue(self.work("quarantine/maven/dev/duma/android/hal/hal-contract/0.0.16/hal-contract-0.0.16.pom").exists())

    def test_npm_integrity_failure_is_never_published(self):
        self.world.source[self.TGZ16] = b"corrupt"
        m = self.prepare()
        unit = next(u for u in m["npm"] if u["version"] == "0.0.16")
        self.assertTrue(unit["integrity_failed"])
        self.assertIsNone(unit["file"])
        self.assertFalse(self.work("npm/kduma-autoid-hal-client/kduma-autoid-hal-client-0.0.16.tgz").exists())
        rows = {r["key"]: r for r in self.m.plan()}
        self.assertEqual(rows["npm:@kduma-autoid/hal-client@0.0.16"]["status"], "integrity_failed")
        stats = self.m.import_()
        self.assertEqual(stats["integrity_failed"], 1)
        self.assertFalse(any("0.0.16" in " ".join(c) and c[0] == "npm" for c in self.sreg.calls))
        self.assertNotIn("0.0.16", self.world.registry_npm["@kduma-autoid/hal-client"]["versions"])
        self.assertIn("npm:@kduma-autoid/hal-client@0.0.16", self.m.report())
        self.assertEqual(mg.main(["plan", "--workdir", self.tmp.name, "--registry", REG, "--token", "p:s"], gh=self.gh,
                                 http=self.world, sreg=self.sreg, log=self.logs.append), 1)

    def test_npm_refetch_after_source_fixed(self):
        good = self.world.source[self.TGZ16]
        self.world.source[self.TGZ16] = b"corrupt"
        self.prepare()
        self.world.source[self.TGZ16] = good
        self.m.download()
        m = self.m.manifest()
        self.assertFalse(next(u for u in m["npm"] if u["version"] == "0.0.16")["integrity_failed"])


class StalePackumentTest(Base):
    def test_publish_race_with_identical_content_is_not_a_conflict(self):
        self.prepare()
        real = self.sreg.run

        def racing(args, token=None):
            if args[0] == "npm" and "0.0.16" in args[args.index("--archive") + 1]:
                real(args)           # registers the content (as another run would have) ...
                return 2, "version already published"  # ... but this call reports "exists"
            return real(args)

        self.sreg.run = racing
        stats = self.m.import_()
        key = "npm:@kduma-autoid/hal-client@0.0.16"
        self.assertEqual(self.m._state()["units"][key]["status"], "identical")
        self.assertNotIn("conflict", stats)

    def test_exit_2_without_the_version_in_the_registry_is_a_failure(self):
        self.prepare()
        real = self.sreg.run
        self.sreg.run = lambda args: (2, "error: unexpected argument") if args[0] == "npm" else real(args)
        stats = self.m.import_()
        self.assertEqual(stats["failed"], 3)
        self.assertNotIn("conflict", stats)
        self.assertEqual(self.m._state()["units"]["npm:@kduma-autoid/hal-client@0.0.16"]["status"], "failed")


class CliTest(Base):
    def test_main_runs_all_commands(self):
        argv = ["--workdir", self.tmp.name, "--registry", REG, "--token", "p:s"]
        run = lambda *a: mg.main([a[0], *argv, *a[1:]], gh=self.gh, http=self.world, sreg=self.sreg, log=self.logs.append)  # noqa: E731
        self.assertEqual(run("inventory"), 0)
        self.assertEqual(run("download"), 0)
        self.assertEqual(run("manifest"), 0)
        self.assertEqual(run("plan"), 0)
        self.assertEqual(run("import", "--dry-run"), 0)
        self.assertEqual(run("import"), 0)
        self.assertEqual(run("verify"), 0)
        self.assertEqual(run("report"), 0)
        self.assertEqual(run("import"), 0)

    def test_missing_token_exit_code(self):
        self.cfg.token = None
        self.m.inventory()
        self.m.download()
        self.m.manifest()
        self.assertEqual(mg.main(["plan", "--workdir", self.tmp.name, "--registry", REG, "--token", ""], gh=self.gh, http=self.world,
                                 sreg=self.sreg, log=self.logs.append), 2)


class LoginBase(Base):
    def setUp(self):
        super().setUp()
        self.cfg.token = None
        self.cfg.login = True
        self.prepare()

    def publish_calls(self):
        return [(c, t) for c, t in zip(self.sreg.calls, self.sreg.tokens)]


class LoginImportTest(LoginBase):
    def test_reads_use_one_pull_token_and_publishes_use_batch_tokens(self):
        self.cfg.login_batch = 4
        stats = self.m.import_()
        self.assertEqual(stats["published"], 6)
        self.assertEqual(self.sreg.logins[0], None)  # the pull token: no --publish
        self.assertEqual(sum(1 for x in self.sreg.logins if x is None), 1)
        batches = [x for x in self.sreg.logins if x is not None]
        self.assertEqual([len(b) for b in batches], [4, 2])
        self.assertEqual(self.sreg.tokens[:4], ["tok-1"] * 4)
        self.assertEqual(self.sreg.tokens[4:], ["tok-2"] * 2)
        reads = {h["Authorization"] for url, h in self.world.requests if url.startswith(REG)}
        self.assertEqual(reads, {"Bearer tok-0"})

    def test_refused_session_is_retried_with_half_the_batch(self):
        self.cfg.login_batch = 100
        self.sreg.max_session = 3
        stats = self.m.import_()
        self.assertEqual(stats["published"], 6)
        sizes = [len(x) for x in self.sreg.logins if x is not None]
        self.assertEqual(sizes, [6, 3, 3])  # 6 refused, then 3 + 3
        self.assertTrue(any("retrying as 3 + 3" in line for line in self.logs))

    def test_session_refused_for_a_single_version_is_an_error(self):
        self.cfg.login_batch = 100
        self.sreg.max_session = 0
        with self.assertRaises(mg.LoginSessionError):
            self.m.import_()

    def test_expired_static_pull_token_says_expired_not_missing_grant(self):
        self.cfg.token = "p:expired"
        self.cfg.login = False
        self.world.expired_tokens = {"p:expired"}
        with self.assertRaises(mg.MigrationError) as cm:
            self.m._target_get(f"{REG}/maven/x.sha256")
        self.assertIn("invalid or expired", str(cm.exception))
        self.assertNotIn("needs a READ grant", str(cm.exception))

    def test_publish_arguments_for_maven_and_npm(self):
        self.cfg.login_batch = 100
        self.m.import_()
        (batch,) = [x for x in self.sreg.logins if x is not None]
        self.assertIn("maven:dev.duma.android.hal:hal-contract@0.0.16", batch)
        self.assertIn("maven:dev.duma.android.hal.vendor:sunmi-customer-api@1.3.48", batch)
        self.assertIn("npm:@kduma-autoid/hal-client@0.1.0-beta.1", batch)
        self.assertEqual(len(batch), 6)

    def test_static_token_for_reads_is_used_without_pull_login(self):
        self.cfg.token = "proj:secret"
        self.m.import_()
        self.assertTrue(all(x is not None for x in self.sreg.logins))
        reads = {h["Authorization"] for url, h in self.world.requests if url.startswith(REG)}
        self.assertEqual(reads, {"Bearer proj:secret"})
        self.assertNotIn("proj:secret", self.sreg.tokens)

    def test_dry_run_never_logs_in(self):
        self.cfg.token = "proj:secret"
        stats = self.m.import_(dry_run=True)
        self.assertEqual(stats, {"would-publish": 6})
        self.assertEqual(self.sreg.logins, [])
        self.assertTrue(any("sreg login --publish maven:" in line for line in self.logs))

    def test_sreg_dry_run_uses_publish_tokens(self):
        stats = self.m.import_(sreg_dry_run=True)
        self.assertEqual(stats["sreg-dry-run-ok"], 6)
        self.assertTrue(all(t and t.startswith("tok-") and t != "tok-0" for t in self.sreg.tokens))
        self.assertTrue(all("--dry-run" in c for c in self.sreg.calls))

    def test_expired_publish_token_is_renewed_once_for_the_rest_of_the_batch(self):
        self.cfg.login_batch = 100
        self.sreg.rejected_tokens = {"tok-1"}
        stats = self.m.import_()
        self.assertEqual(stats["published"], 6)
        batches = [x for x in self.sreg.logins if x is not None]
        self.assertEqual(len(batches), 2)
        self.assertEqual(len(batches[0]), 6)
        self.assertEqual(batches[1], batches[0])  # failed on the very first unit: all six still pending
        self.assertEqual(set(self.sreg.tokens[1:]), {"tok-2"})

    def test_renewal_covers_only_remaining_units(self):
        self.cfg.login_batch = 100
        real = self.sreg.run
        seen = {"n": 0}

        def expiring(args, token=None):
            seen["n"] += 1
            if seen["n"] == 3 and token == "tok-1":
                return 1, "401 token expired"
            return real(args, token=token)

        self.sreg.run = expiring
        stats = self.m.import_()
        self.assertEqual(stats["published"], 6)
        first, second = [x for x in self.sreg.logins if x is not None]
        self.assertEqual(second, first[2:])

    def test_renewal_is_bounded(self):
        self.cfg.login_batch = 100
        self.sreg.run = lambda args, token=None: (1, "401 unauthorized")
        stats = self.m.import_()
        self.assertEqual(stats["failed"], 6)
        self.assertEqual(len([x for x in self.sreg.logins if x is not None]), 2)

    def test_non_auth_failure_does_not_relogin(self):
        self.sreg.fail_keys = ("dev.duma.android.hal.vendor:sunmi-customer-api",)
        stats = self.m.import_()
        self.assertEqual(stats["failed"], 1)
        self.assertEqual(len([x for x in self.sreg.logins if x is not None]), 1)

    def test_pull_token_expiry_triggers_one_new_login(self):
        self.world.expired_tokens = {"tok-0"}
        self.m._read_token()
        self.m._target_get(f"{REG}/maven/x.sha256")
        self.assertEqual(sum(1 for x in self.sreg.logins if x is None), 2)

    def test_tokens_never_appear_in_logs_or_state(self):
        self.sreg.rejected_tokens = {"tok-1"}
        real = self.sreg.run
        self.sreg.run = lambda args, token=None: (1, f"boom {token}") if token == "tok-2" else real(args, token=token)
        self.m.import_()
        self.m.verify()
        blob = "\n".join(self.logs) + (Path(self.tmp.name) / "state.json").read_text()
        for tok in ("tok-0", "tok-1", "tok-2"):
            self.assertNotIn(tok, blob)
        for path in Path(self.tmp.name).rglob("*.json"):
            self.assertNotIn("tok-", path.read_text())


class PropagationTest(Base):
    def setUp(self):
        super().setUp()
        self.world.clock = self.clock
        self.world.lag = 45
        self.prepare()

    def test_import_waits_until_a_version_is_visible(self):
        real = self.sreg.run

        def lagging(args, token=None):  # published, but the answer says "exists" while the registry still hides it
            real(args)
            return (2, "version already published") if args[0] == "npm" else (0, "published")

        self.sreg.run = lagging
        stats = self.m.import_()
        self.assertEqual(stats.get("failed", 0), 0)
        self.assertEqual(stats["identical"], 3)
        self.assertTrue(self.clock.t >= 45)

    def test_import_gives_up_after_the_bound(self):
        self.sreg.run = lambda args, token=None: (2, "version already published") if args[0] == "npm" else (0, "ok")
        stats = self.m.import_()
        self.assertEqual(stats["failed"], 3)
        self.assertEqual(self.clock.t, 3 * 180)

    def test_post_publish_check_polls_then_succeeds(self):
        answers = iter([("new", []), ("new", []), ("identical", [])])
        status, _ = self.m._wait_visible(lambda: next(answers))
        self.assertEqual(status, "identical")
        self.assertEqual(self.clock.sleeps, [15, 15])
        self.assertTrue(any("not visible in the registry yet" in line for line in self.logs))

    def test_wait_is_bounded(self):
        status, _ = self.m._wait_visible(lambda: ("new", []))
        self.assertEqual(status, "new")
        self.assertEqual(self.clock.t, 180)

    def test_conflict_is_returned_at_once(self):
        status, _ = self.m._wait_visible(lambda: ("conflict", ["x"]))
        self.assertEqual(status, "conflict")
        self.assertEqual(self.clock.sleeps, [])

    def test_verify_waits_for_propagation(self):
        self.world.lag = 0
        self.m.import_()
        self.world.lag, self.world.visible_at = 45, self.clock.t + 45
        self.assertEqual(self.m.verify()["problems"], [])
        self.assertGreaterEqual(self.clock.t, 45)

    def test_verify_content_mismatch_does_not_wait(self):
        self.world.lag = 0
        self.m.import_()
        self.world.registry_maven["dev/duma/android/hal/hal-contract/0.0.17/hal-contract-0.0.17.aar"] = "00" * 32
        problems = self.m.verify()["problems"]
        self.assertTrue(any("sha256 differs" in p for p in problems))
        self.assertEqual(self.clock.sleeps, [])

    def test_verify_missing_is_reported_after_the_bound(self):
        self.world.lag = 0
        self.m.import_()
        del self.world.registry_npm["@kduma-autoid/hal-client"]["versions"]["0.0.16"]
        self.assertTrue(any("0.0.16" in p for p in self.m.verify()["problems"]))
        self.assertEqual(self.clock.t, 180)


class LoginCliTest(LoginBase):
    def test_main_with_login_flags(self):
        argv = ["--workdir", self.tmp.name, "--registry", REG, "--token", "", "--login"]
        run = lambda *a: mg.main([a[0], *argv, *a[1:]], gh=self.gh, http=self.world, sreg=self.sreg, log=self.logs.append)  # noqa: E731
        self.assertEqual(run("import", "--dry-run", "--login-batch", "2"), 0)
        self.assertEqual(sum("DRY-RUN batch" in line for line in self.logs), 3)
        self.assertEqual(self.sreg.logins, [None])  # only the pull token for the comparison, no publish token
        self.assertEqual(run("import", "--login-batch", "100"), 0)
        self.assertEqual(run("verify"), 0)


class SregLoginTest(unittest.TestCase):
    def test_parse_login_output(self):
        self.assertEqual(mg.parse_login_output("export REGISTRY_TOKEN='abc:def'\n"), "abc:def")
        with self.assertRaises(mg.MigrationError):
            mg.parse_login_output("nothing useful\n")

    @staticmethod
    def fake_popen(seen, returncode=0, out="export REGISTRY_TOKEN='t0k'\n", err="approve: https://x/y\n"):
        import io

        def popen(cmd, **kw):
            seen.update(cmd=cmd, kw=kw)
            p = type("P", (), {})()
            p.stdout, p.stderr, p.returncode = io.StringIO(out), io.StringIO(err), returncode
            p.wait = lambda: returncode
            return p
        return popen

    def test_login_command_line_and_environment(self):
        seen = {}
        s = mg.Sreg("sreg", REG, "static:tok", popen=self.fake_popen(seen))
        self.assertEqual(s.login(["maven:g:a@1", "npm:@s/n@2"]), "t0k")
        self.assertEqual(seen["cmd"], ["sreg", "login", "--publish", "maven:g:a@1", "--publish", "npm:@s/n@2"])
        self.assertNotIn("REGISTRY_TOKEN", seen["kw"]["env"])
        self.assertEqual(seen["kw"]["env"]["REGISTRY_URL"], REG)

    def test_login_session_error_is_recognised_from_stderr(self):
        for err in ("error: HTTP 400 invalid_request\n", "request url too long\n"):
            s = mg.Sreg("sreg", REG, popen=self.fake_popen({}, 1, "", err))
            with self.assertRaises(mg.LoginSessionError):
                s.login(["maven:g:a@1"])
        s = mg.Sreg("sreg", REG, popen=self.fake_popen({}, 1, "", "denied by user\n"))
        with self.assertRaises(mg.MigrationError) as cm:
            s.login(["maven:g:a@1"])
        self.assertNotIsInstance(cm.exception, mg.LoginSessionError)

    def test_scopes_budget_split(self):
        specs = [f"maven:dev.duma.android.hal:some-artifact-{n}@0.0.{n}" for n in range(300)]
        parts = mg.split_for_budget(specs)
        self.assertGreater(len(parts), 1)
        self.assertEqual([x for p in parts for x in p], specs)
        self.assertTrue(all(mg.scopes_encoded_length(p) <= mg.LOGIN_SCOPE_BUDGET for p in parts))
        self.assertEqual(mg.split_for_budget(specs[:3]), [specs[:3]])

    def test_run_token_override(self):
        envs = []
        fake = lambda cmd, **kw: (envs.append(kw["env"]), type("P", (), {"returncode": 0, "stdout": "", "stderr": ""})())[1]  # noqa: E731
        s = mg.Sreg("sreg", REG, "static:tok", run=fake)
        s.run(["x"])
        s.run(["x"], token="batch")
        self.assertEqual([e["REGISTRY_TOKEN"] for e in envs], ["static:tok", "batch"])


class HelpersTest(unittest.TestCase):
    def test_semver_order(self):
        vs = ["1.0.0", "1.0.0-beta.2", "1.0.0-beta.11", "0.0.17", "1.0.0-alpha", "0.0.9", "1.0.0-rc.1"]
        self.assertEqual(sorted(vs, key=mg.semver_key),
                         ["0.0.9", "0.0.17", "1.0.0-alpha", "1.0.0-beta.2", "1.0.0-beta.11", "1.0.0-rc.1", "1.0.0"])

    def test_simulate_dist_tags(self):
        self.assertEqual(mg.simulate_dist_tags({"1.0.0": "latest", "1.1.0": "latest", "2.0.0-beta.1": "beta", "1.2.0-rc.1": "next"}),
                         {"latest": "1.1.0", "beta": "2.0.0-beta.1", "next": "1.2.0-rc.1"})
        self.assertEqual(mg.simulate_dist_tags({"1.0.0": "legacy", "2.0.0": "legacy"})["latest"], "2.0.0")

    def test_choose_tag(self):
        self.assertEqual(mg.choose_tag("1.0.0", {"latest": "1.0.0", "stable": "1.0.0"}), ("stable", ["latest"]))
        self.assertEqual(mg.choose_tag("1.0.0", {"latest": "1.0.0"}), ("latest", []))
        self.assertEqual(mg.choose_tag("0.9.0", {"latest": "1.0.0"}), (None, []))

    def test_parse_json_stream(self):
        self.assertEqual(mg.parse_json_stream('[{"a":1}]\n[{"a":2}]', True), [{"a": 1}, {"a": 2}])
        self.assertEqual(mg.parse_json_stream('{"login":"x"}', False), {"login": "x"})

    def test_split_candidates(self):
        self.assertEqual(mg.split_candidates("dev.duma.android.hal.vendor.sunmi-x"), [("dev.duma.android.hal.vendor", "sunmi-x")])
        self.assertEqual(mg.split_candidates("dev.duma.android.hal.hal-contract"), [("dev.duma.android.hal", "hal-contract")])
        self.assertEqual(mg.split_candidates("a.b.c")[0], ("a.b", "c"))

    def test_module_file_names(self):
        data = json.dumps({"variants": [{"files": [{"url": "a-1-sources.jar"}, {"url": "../x"}]}]}).encode()
        self.assertEqual(mg.module_file_names(data), ["a-1-sources.jar"])


if __name__ == "__main__":
    unittest.main()

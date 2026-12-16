#!/usr/bin/env python3
"""One-time migration of the GitHub Packages (Maven + npm) of kduma-autoid/android-hal-service
to the Serverless Registry (plan section 16.1).  Python 3 standard library only.

Runs on the owner's Mac: `gh` (authenticated, scope read:packages) reads the source, `sreg` (configured
for the registry) writes the target.  Nothing is ever deleted or overwritten, in either system.

Sub-commands (each is resumable and idempotent; work dir default ./migration-work):
  inventory   list all Maven / npm packages and versions of the repository (gh api, paginated)
  download    fetch every original artifact (Maven pom/aar/jar/module/sources/javadoc/classifiers, npm
              tarballs + packuments with dist-tags); source checksums are verified while downloading
  manifest    write manifest.json: sha256 of every downloaded file
  plan        compare the manifest with the target registry (authenticated GETs) and print what an
              import would do: new / identical / conflict / unsupported.  Writes nothing remote.
  import      publish the "new" units with sreg (Maven: one Maven-2 tree per artifact version, no
              checksum files; npm: tarballs by ascending semver with the original dist-tag as --tag).
              A version that exists with different content is reported and skipped, never replaced.
  verify      compare manifest and target: every file's sha256, all versions, npm integrity and dist-tags
  report      write report.md (Polish) summarising inventory, import state and verification

Environment: REGISTRY_URL (default https://registry.caston.pl) and REGISTRY_TOKEN (project:secret, a
credential with READ + publish grants; sreg reads the same variables).

Authentication, two ways:
  static   REGISTRY_TOKEN / --token with read + publish roles (the original mode, unchanged).
  login    --login (no static key; the credential needs a `login` secret).  Reads use REGISTRY_TOKEN when set
           (e.g. after `eval "$(sreg login)"`), otherwise one pull token from `sreg login` per process.  `import`
           publishes in batches of --login-batch versions: before each batch it runs
           `sreg login --publish <eco>:<package>@<version> ...` (browser approval, 15 min token) and gives that
           token to the sreg publish calls only; an expired token is renewed once per batch.  `import --dry-run`
           asks for no publish token (a pull token only, for the comparison); `--sreg-dry-run` needs the publish tokens too.  Tokens live in memory only.
Just-published versions can take ~1 minute to appear: `import` and `verify` wait up to --settle-timeout.
"""
from __future__ import annotations

import argparse
import base64
import datetime
import hashlib
import json
import os
import re
import shutil
import subprocess
import sys
import threading
import time
import urllib.error
import urllib.parse
import urllib.request
import xml.etree.ElementTree as ET
from dataclasses import dataclass, field
from pathlib import Path

DEFAULT_REGISTRY = "https://registry.caston.pl"
KNOWN_GROUPS = ("dev.duma.android.hal.vendor", "dev.duma.android.hal")  # longest first
CHECKSUM_SUFFIXES = (".md5", ".sha1", ".sha256", ".sha512")
TAG_RE = re.compile(r"^[a-z][a-z0-9._-]{0,63}$")
EXPECTED_BY_PLAN = {"maven": (8, 46), "npm": (17, 154)}  # plan 16.1 inventory, for the report only


class MigrationError(Exception):
    """Fatal problem (bad credentials, unreadable source): the run stops."""


# ----------------------------------------------------------------------------------- semver


def parse_semver(v: str):
    m = re.match(r"^(\d+)\.(\d+)\.(\d+)(?:-([0-9A-Za-z.-]+))?(?:\+([0-9A-Za-z.-]+))?$", v)
    if not m:
        return None
    pre = m.group(4)
    return int(m.group(1)), int(m.group(2)), int(m.group(3)), pre.split(".") if pre else None, m.group(5)


def semver_key(v: str):
    """Sort key following semver precedence; unparsable versions sort first, by text."""
    p = parse_semver(v)
    if p is None:
        return (0, (), 0, (), v)
    major, minor, patch, pre, _ = p
    if pre is None:
        return (1, (major, minor, patch), 1, (), "")
    ids = tuple((0, int(x), "") if x.isdigit() else (1, 0, x) for x in pre)
    return (1, (major, minor, patch), 0, ids, "")


def is_prerelease(v: str) -> bool:
    p = parse_semver(v)
    return bool(p and p[3])


def simulate_dist_tags(published: dict[str, str]) -> dict[str, str]:
    """Dist-tags the registry will serve (registry.md): each tag -> highest version published with it;
    `latest` falls back to the highest stable, `next` to the highest prerelease. `published`: version -> tag."""
    tags: dict[str, str] = {}
    for version in sorted(published, key=semver_key):
        tags[published[version]] = version  # ascending, so the last (highest) wins
    stable = [v for v in published if not is_prerelease(v)]
    pre = [v for v in published if is_prerelease(v)]
    if "latest" not in tags and stable:
        tags["latest"] = max(stable, key=semver_key)
    if "next" not in tags and pre:
        tags["next"] = max(pre, key=semver_key)
    return tags


def choose_tag(version: str, source_tags: dict[str, str]) -> tuple[str | None, list[str]]:
    """Tag to publish `version` with. Returns (tag or None for sreg's default, tags that cannot be kept).
    A version can be published with ONE tag; `latest`/`next` are derived by the registry, so prefer another tag."""
    mine = sorted(t for t, v in source_tags.items() if v == version)
    if not mine:
        return None, []
    preferred = [t for t in mine if t not in ("latest", "next")] or mine
    chosen = preferred[0]
    return chosen, [t for t in mine if t != chosen]


# ----------------------------------------------------------------------------- runners (injectable)


class _StripAuthOnRedirect(urllib.request.HTTPRedirectHandler):
    """Presigned storage URLs reject a foreign Authorization header: drop it when the host changes."""

    def redirect_request(self, req, fp, code, msg, headers, newurl):
        new = super().redirect_request(req, fp, code, msg, headers, newurl)
        if new is not None and urllib.parse.urlsplit(newurl).netloc != urllib.parse.urlsplit(req.full_url).netloc:
            new.headers.pop("Authorization", None)
            new.unredirected_hdrs.pop("Authorization", None)
        return new


class Http:
    """GET-only HTTP client: get(url, headers) -> (status, body). Never raises on HTTP status codes."""

    def __init__(self, timeout: int = 120, retries: int = 3, sleep=time.sleep):
        self.timeout, self.retries, self.sleep = timeout, retries, sleep
        self._opener = urllib.request.build_opener(_StripAuthOnRedirect)

    def get(self, url: str, headers: dict | None = None) -> tuple[int, bytes]:
        req = urllib.request.Request(url, headers={"User-Agent": "hal-registry-migration", **(headers or {})})
        last = (0, b"")
        for attempt in range(self.retries):
            try:
                with self._opener.open(req, timeout=self.timeout) as resp:
                    return resp.status, resp.read()
            except urllib.error.HTTPError as e:
                last = (e.code, e.read() if e.fp else b"")
                if e.code < 500:
                    return last
            except (urllib.error.URLError, TimeoutError) as e:
                last = (0, str(e).encode())
            self.sleep(2 ** attempt)
        return last


class Gh:
    """Thin wrapper over the local `gh` CLI (read-only calls)."""

    def __init__(self, run=subprocess.run):
        self._run = run

    def _gh(self, *args: str) -> str:
        proc = self._run(["gh", *args], capture_output=True, text=True)
        if proc.returncode != 0:
            raise MigrationError(f"gh {' '.join(args)} failed: {proc.stderr.strip()}")
        return proc.stdout

    def api(self, path: str, paginate: bool = False) -> list | dict:
        out = self._gh("api", *(["--paginate"] if paginate else []), path)
        return parse_json_stream(out, flatten=paginate)

    def token(self) -> str:
        return self._gh("auth", "token").strip()

    def login(self) -> str:
        return str(self.api("/user")["login"])  # type: ignore[index]


def parse_json_stream(text: str, flatten: bool) -> list | dict:
    """`gh api --paginate` prints one JSON document per page, concatenated. Merge list pages."""
    dec = json.JSONDecoder()
    docs, i = [], 0
    while i < len(text):
        while i < len(text) and text[i].isspace():
            i += 1
        if i >= len(text):
            break
        doc, i = dec.raw_decode(text, i)
        docs.append(doc)
    if flatten:
        merged: list = []
        for d in docs:
            merged.extend(d if isinstance(d, list) else [d])
        return merged
    return docs[0] if docs else {}


LOGIN_EXPORT_RE = re.compile(r"""^\s*export\s+REGISTRY_TOKEN=(?:'([^']*)'|"([^"]*)"|(\S+))\s*$""")
# sreg's wording for a refused / expired token is not documented precisely: match the usual signs.
AUTH_ERROR_RE = re.compile(r"\b(401|403)\b|unauthori[sz]ed|forbidden|expired|invalid token|token .*(rejected|refused)", re.I)


# `sreg login --publish ...` fails at session creation (before any browser step) when the approval URL would be too
# long: the registry answers 400 invalid_request (api.md 6.20: the resulting url is at most 8000 characters).
SESSION_ERROR_RE = re.compile(r"\b400\b|invalid_request|too long|too large|\b414\b|\b431\b|url.*(length|limit)", re.I)
# The approval URL carries the scopes as base64url(JSON); stay well below the 8000 character limit.
LOGIN_SCOPE_BUDGET = 7000


class LoginSessionError(MigrationError):
    """`sreg login` could not create the approval session (typically: too many scopes for the 8000 character URL)."""


def scopes_encoded_length(specs: list[str]) -> int:
    """Length of base64url(JSON array of the scopes), the part of the approval URL that grows with the batch."""
    return len(base64.urlsafe_b64encode(json.dumps(specs, separators=(",", ":")).encode()).rstrip(b"="))


def split_for_budget(specs: list, key=lambda x: x, budget: int = LOGIN_SCOPE_BUDGET) -> list[list]:
    """Halve `specs` until each part's encoded scopes fit the budget (a single version always stays as is)."""
    if len(specs) > 1 and scopes_encoded_length([key(x) for x in specs]) > budget:
        half = len(specs) // 2
        return split_for_budget(specs[:half], key, budget) + split_for_budget(specs[half:], key, budget)
    return [list(specs)]


def parse_login_output(stdout: str) -> str:
    """Token from the one stdout line of `sreg login`: `export REGISTRY_TOKEN='...'` (docs/cli-auth.md, `--login`).
    This is the only place that knows the output format."""
    for line in stdout.splitlines():
        m = LOGIN_EXPORT_RE.match(line)
        if m:
            token = next(g for g in m.groups() if g is not None)
            if token:
                return token
    raise MigrationError("`sreg login` printed no `export REGISTRY_TOKEN=...` line")


class Sreg:
    """Runs the `sreg` CLI; returns (exit code, combined output)."""

    def __init__(self, binary: str = "sreg", registry: str = DEFAULT_REGISTRY, token: str | None = None, run=subprocess.run,
                 popen=subprocess.Popen):
        self.binary, self.registry, self.token, self._run, self._popen = binary, registry, token, run, popen

    def run(self, args: list[str], token: str | None = None) -> tuple[int, str]:
        """`token` (a login publish token) replaces the static one for this subprocess only."""
        env = dict(os.environ, REGISTRY_URL=self.registry)
        if token or self.token:
            env["REGISTRY_TOKEN"] = token or self.token
        proc = self._run([self.binary, *args], capture_output=True, text=True, env=env)
        return proc.returncode, (proc.stdout or "") + (proc.stderr or "")

    def login(self, publish: list[str] | None = None) -> str:
        """`sreg login [--publish <eco>:<package>@<version>]...`: browser approval, returns the token (memory only).
        stderr (the approval link) is left attached to the terminal; stdout carries just the export line."""
        args = ["login"]
        for spec in publish or []:
            args += ["--publish", spec]
        env = dict(os.environ, REGISTRY_URL=self.registry)
        env.pop("REGISTRY_TOKEN", None)
        # stderr (the approval link) is forwarded live to the terminal and also kept, to recognise a session creation error.
        proc = self._popen([self.binary, *args], stdout=subprocess.PIPE, stderr=subprocess.PIPE, text=True, env=env)
        err: list[str] = []

        def tee() -> None:
            for line in proc.stderr:
                err.append(line)
                sys.stderr.write(line)
                sys.stderr.flush()

        reader = threading.Thread(target=tee, daemon=True)
        reader.start()
        out = proc.stdout.read()
        proc.wait()
        reader.join(5)
        if proc.returncode != 0:
            text = "".join(err)
            if SESSION_ERROR_RE.search(text):
                raise LoginSessionError(f"`sreg login` could not create the approval session (exit {proc.returncode}): "
                                        f"{text.strip()[-300:]}")
            raise MigrationError(f"`sreg login` failed (exit {proc.returncode}): refused, expired or timed out")
        return parse_login_output(out)


# ------------------------------------------------------------------------------------ helpers


def sha256_file(path: Path) -> str:
    h = hashlib.sha256()
    with path.open("rb") as f:
        for chunk in iter(lambda: f.read(1 << 20), b""):
            h.update(chunk)
    return h.hexdigest()


def npm_integrity(sha256_hex: str) -> str:
    return "sha256-" + base64.b64encode(bytes.fromhex(sha256_hex)).decode()


def write_json(path: Path, data) -> None:
    path.parent.mkdir(parents=True, exist_ok=True)
    tmp = path.with_suffix(path.suffix + ".tmp")
    tmp.write_text(json.dumps(data, indent=2, sort_keys=True, ensure_ascii=False) + "\n", encoding="utf-8")
    tmp.replace(path)


def read_json(path: Path, default=None):
    return json.loads(path.read_text(encoding="utf-8")) if path.exists() else default


def now() -> str:
    return datetime.datetime.now(datetime.timezone.utc).strftime("%Y-%m-%dT%H:%M:%SZ")


def group_path(group: str) -> str:
    return group.replace(".", "/")


def maven_unit_key(group: str, artifact: str, version: str) -> str:
    return f"maven:{group}:{artifact}:{version}"


def npm_unit_key(name: str, version: str) -> str:
    return f"npm:{name}@{version}"


def parse_pom_packaging(pom: bytes) -> tuple[str, str | None, str | None, str | None]:
    root = ET.fromstring(pom)
    ns = {"m": root.tag[1:root.tag.index("}")]} if root.tag.startswith("{") else {}
    q = (lambda n: f"m:{n}") if ns else (lambda n: n)

    def text(name):
        el = root.find(q(name), ns)
        return el.text.strip() if el is not None and el.text else None

    return text("packaging") or "jar", text("groupId"), text("artifactId"), text("version")


def split_candidates(package_name: str) -> list[tuple[str, str]]:
    """GitHub names a Maven package `<groupId>.<artifactId>`; list possible (group, artifact) splits."""
    for group in KNOWN_GROUPS:
        if package_name.startswith(group + "."):
            return [(group, package_name[len(group) + 1:])]
    parts = package_name.split(".")
    return [(".".join(parts[:i]), ".".join(parts[i:])) for i in range(len(parts) - 1, 0, -1)]


def module_file_names(module_json: bytes) -> list[str]:
    """File names (relative to the version directory) a Gradle .module lists; covers classifiers."""
    names: list[str] = []
    try:
        data = json.loads(module_json)
    except ValueError:
        return names
    for variant in data.get("variants", []):
        for f in variant.get("files", []):
            url = f.get("url") or f.get("name")
            if url and "/" not in url:
                names.append(url)
    return sorted(set(names))


# ------------------------------------------------------------------------------------ config


@dataclass
class Config:
    workdir: Path
    org: str = "kduma-autoid"
    repo: str = "android-hal-service"
    owner_type: str = "orgs"  # `orgs` or `users` (GitHub REST path segment)
    registry: str = DEFAULT_REGISTRY
    token: str | None = None
    extra_classifiers: list[str] = field(default_factory=list)
    log: object = print
    login: bool = False          # no static token: read with a `sreg login` pull token, publish with batch tokens
    login_batch: int = 20        # versions per `sreg login --publish` approval (registry default 20; URL limit ~40-50)
    settle_timeout: float = 180  # seconds to wait for a new version to become visible (registry propagation)
    settle_interval: float = 15

    @property
    def maven_source(self) -> str:
        return f"https://maven.pkg.github.com/{self.org}/{self.repo}"

    @property
    def npm_source(self) -> str:
        return "https://npm.pkg.github.com"

    @property
    def scope(self) -> str:
        return "@" + self.org.lower()

    def path(self, *parts: str) -> Path:
        return self.workdir.joinpath(*parts)


@dataclass
class _Work:
    """One version to publish: `build()` makes the sreg arguments (staging files when needed)."""
    key: str
    spec: str                      # `<eco>:<package>@<version>` as `sreg login --publish` wants it
    build: object
    recheck: object
    cleanup: object = None

    def finish(self) -> None:
        if self.cleanup:
            self.cleanup()


class _BatchToken:
    """Publish token of one batch (15 minutes); renewed at most once, for the versions not yet published."""

    def __init__(self, mig: "Migrator", specs: list[str]):
        self.mig, self.specs, self.pos, self.renewals = mig, specs, 0, 0
        self.token = mig._remember(mig.sreg.login(specs))

    def renew_allowed(self) -> bool:
        return self.renewals < 1

    def renew(self) -> None:
        self.renewals += 1
        remaining = self.specs[self.pos:]
        self.mig.log(f"login: new publish token for the remaining {len(remaining)} version(s); approve it in the browser")
        self.token = self.mig._remember(self.mig.sreg.login(remaining))


class Migrator:
    def __init__(self, cfg: Config, gh: Gh, http: Http, sreg: Sreg, sleep=time.sleep, monotonic=time.monotonic):
        self.cfg, self.gh, self.http, self.sreg = cfg, gh, http, sreg
        self.log = cfg.log
        self.sleep, self.monotonic = sleep, monotonic
        self._pull: str | None = None      # login pull token, memory only
        self._secrets: set[str] = set()    # every token seen, scrubbed from anything we log or store
        self._src_headers: dict | None = None
        self._packuments: dict[str, dict | None] = {}

    # ------------------------------------------------------------------ source auth
    def src_maven_headers(self) -> dict:
        if self._src_headers is None:
            raw = f"{self.gh.login()}:{self.gh.token()}".encode()
            self._src_headers = {"Authorization": "Basic " + base64.b64encode(raw).decode()}
        return self._src_headers

    def src_npm_headers(self) -> dict:
        return {"Authorization": f"Bearer {self.gh.token()}"}

    # ------------------------------------------------------------------ inventory
    def inventory(self) -> dict:
        c = self.cfg
        result: dict = {"created": now(), "org": c.org, "repo": c.repo, "maven": [], "npm": [], "warnings": []}
        for eco in ("maven", "npm"):
            packages = self.gh.api(f"/{c.owner_type}/{c.org}/packages?package_type={eco}&per_page=100", paginate=True)
            for pkg in sorted(packages, key=lambda p: p["name"]):  # type: ignore[arg-type]
                full = (pkg.get("repository") or {}).get("full_name")
                if full and full.lower() != f"{c.org}/{c.repo}".lower():
                    result["warnings"].append(f"{eco} package {pkg['name']} belongs to {full}: skipped")
                    continue
                if not full:
                    result["warnings"].append(f"{eco} package {pkg['name']} is not linked to a repository: included")
                versions = self.gh.api(
                    f"/{c.owner_type}/{c.org}/packages/{eco}/{urllib.parse.quote(pkg['name'], safe='')}/versions?per_page=100",
                    paginate=True)
                result[eco].append({
                    "name": pkg["name"],
                    "versions": sorted(({"version": v["name"], "created_at": v.get("created_at")} for v in versions),  # type: ignore[union-attr]
                                       key=lambda v: semver_key(v["version"])),
                })
        write_json(c.path("inventory.json"), result)
        n_maven = sum(len(p["versions"]) for p in result["maven"])
        n_npm = sum(len(p["versions"]) for p in result["npm"])
        self.log(f"inventory: Maven {len(result['maven'])} packages / {n_maven} versions, "
                 f"npm {len(result['npm'])} packages / {n_npm} versions")
        for w in result["warnings"]:
            self.log(f"  warning: {w}")
        return result

    def load_inventory(self) -> dict:
        inv = read_json(self.cfg.path("inventory.json"))
        if inv is None:
            raise MigrationError("no inventory.json; run `inventory` first")
        return inv

    # ------------------------------------------------------------------ download
    def _fetch(self, url: str, headers: dict) -> bytes | None:
        status, body = self.http.get(url, headers)
        if status == 404:
            return None
        if status in (401, 403):
            raise MigrationError(f"GitHub Packages denied access (HTTP {status}) for {url}: check `gh auth status` / read:packages / SSO")
        if status != 200:
            raise MigrationError(f"GET {url} failed with HTTP {status}")
        return body

    def download(self) -> dict:
        inv = self.load_inventory()
        state = read_json(self.cfg.path("downloads.json"), {"maven": {}, "npm": {}, "problems": []})
        state["problems"] = []
        self._download_maven(inv, state)
        self._download_npm(inv, state)
        write_json(self.cfg.path("downloads.json"), state)
        self.log(f"download: {len(state['maven'])} Maven versions, {len(state['npm'])} npm versions, "
                 f"{len(state['problems'])} problem(s)")
        for p in state["problems"]:
            self.log(f"  problem: {p}")
        return state

    def _download_maven(self, inv: dict, state: dict) -> None:
        headers = self.src_maven_headers()
        for pkg in inv["maven"]:
            for ver in pkg["versions"]:
                version = ver["version"]
                if version.endswith("-SNAPSHOT"):
                    state["problems"].append(f"maven {pkg['name']}:{version} is a SNAPSHOT: not migratable (registry rejects it)")
                    continue
                found = None
                for group, artifact in split_candidates(pkg["name"]):
                    base = f"{self.cfg.maven_source}/{group_path(group)}/{artifact}/{version}/{artifact}-{version}"
                    pom_path = self.cfg.path("maven", group_path(group), artifact, version, f"{artifact}-{version}.pom")
                    pom, pom_ok = self._obtain(pom_path, base + ".pom", headers,
                                               lambda d, u=base + ".pom": self._check_sha1(u, d, headers))
                    if pom is not None or pom_ok is False:
                        found = (group, artifact, base, pom, pom_ok, pom_path)
                        break
                if found is None:
                    state["problems"].append(f"maven {pkg['name']}:{version}: POM not found under any group/artifact split")
                    continue
                group, artifact, base, pom, pom_ok, pom_path = found
                key = maven_unit_key(group, artifact, version)
                vdir = pom_path.parent
                unit = {"group": group, "artifact": artifact, "version": version, "packaging": None,
                        "dir": str(vdir.relative_to(self.cfg.workdir)), "files": {}, "created_at": ver.get("created_at"),
                        "integrity_failed": []}
                state["maven"][key] = unit
                if pom_ok is False:
                    # Never keep, hash or publish a file that fails its source checksum: quarantined, unit refused.
                    unit["integrity_failed"].append(pom_path.name)
                    state["problems"].append(f"{key}: {pom_path.name} does not match the .sha1 published by GitHub (quarantined)")
                    continue
                unit["files"][pom_path.name] = {"sha1_ok": pom_ok}
                try:
                    packaging, pg, pa, pv = parse_pom_packaging(pom)
                except ET.ParseError:
                    state["problems"].append(f"{key}: POM is not valid XML")
                    continue
                unit["packaging"] = packaging
                if (pg, pa, pv) != (group, artifact, version):
                    state["problems"].append(f"{key}: POM coordinates are {pg}:{pa}:{pv}")
                files = unit["files"]
                wanted = [f"{artifact}-{version}.{ext}" for ext in ("module", "jar", "aar")]
                wanted += [f"{artifact}-{version}-{c}.jar" for c in ("sources", "javadoc")]
                for cls in self.cfg.extra_classifiers:
                    wanted += [f"{artifact}-{version}-{cls}.{ext}" for ext in ("jar", "aar", "zip")]
                queue = list(dict.fromkeys(wanted))
                seen = set()
                dir_url = base.rsplit("/", 1)[0]
                while queue:
                    name = queue.pop(0)
                    if name in seen:
                        continue
                    seen.add(name)
                    data, ok = self._obtain(vdir / name, f"{dir_url}/{name}", headers,
                                            lambda d, u=f"{dir_url}/{name}": self._check_sha1(u, d, headers))
                    if ok is False:
                        unit["integrity_failed"].append(name)
                        state["problems"].append(f"{key}: {name} does not match the .sha1 published by GitHub (quarantined)")
                        continue
                    if data is None:
                        continue
                    files[name] = {"sha1_ok": ok}
                    if name.endswith(".module"):  # classifiers named by Gradle module metadata
                        queue.extend(module_file_names(data))
                if packaging in ("jar", "aar") and f"{artifact}-{version}.{packaging}" not in files \
                        and f"{artifact}-{version}.{packaging}" not in unit["integrity_failed"]:
                    state["problems"].append(f"{key}: POM packaging is {packaging} but no main .{packaging} exists")
                self.log(f"  downloaded {key} ({len(files)} files)" + (" INTEGRITY FAILED" if unit["integrity_failed"] else ""))

    def _obtain(self, path: Path, url: str, headers: dict, check) -> tuple[bytes | None, bool | None]:
        """Bytes of a source file, verified. `check(data)` -> True/False/None (None = nothing to compare).
        A cached copy is reused only if it passes the check again; otherwise it is quarantined and the file is
        fetched afresh. A fresh copy that fails is quarantined too and never stored under `path`.
        Returns (data, ok); (None, None) = not found; (None, False) = integrity failure."""
        if path.exists():
            data = path.read_bytes()
            ok = check(data)
            if ok is not False:
                return data, ok
            self._quarantine(path, data)
        data = self._fetch(url, headers)
        if data is None:
            return None, None
        ok = check(data)
        if ok is False:
            self._quarantine(path, data)
            return None, False
        self._save(path, data)
        return data, ok

    def _quarantine(self, path: Path, data: bytes) -> None:
        """Move bad bytes out of the download tree (kept for inspection under <workdir>/quarantine)."""
        rel = path.relative_to(self.cfg.workdir)
        dest = self.cfg.path("quarantine", *rel.parts)
        dest.parent.mkdir(parents=True, exist_ok=True)
        dest.write_bytes(data)
        path.unlink(missing_ok=True)

    def _check_sha1(self, url: str, data: bytes, headers: dict) -> bool | None:
        """Compare with the .sha1 GitHub stores next to the file; None when GitHub offers none."""
        status, body = self.http.get(url + ".sha1", headers)
        if status != 200:
            return None
        return body.decode(errors="replace").strip().split()[0:1] == [hashlib.sha1(data).hexdigest()]

    def _save(self, path: Path, data: bytes) -> None:
        path.parent.mkdir(parents=True, exist_ok=True)
        tmp = path.with_name(path.name + ".part")
        tmp.write_bytes(data)
        tmp.replace(path)

    def _download_npm(self, inv: dict, state: dict) -> None:
        c = self.cfg
        for pkg in inv["npm"]:
            name = f"{c.scope}/{pkg['name']}"
            packument_raw = self._fetch(f"{c.npm_source}/{name}", self.src_npm_headers())
            if packument_raw is None:
                state["problems"].append(f"npm {name}: packument not found")
                continue
            packument = json.loads(packument_raw)
            safe = name.lstrip("@").replace("/", "-")
            write_json(c.path("npm", safe, "packument.json"), packument)
            api_versions = {v["version"] for v in pkg["versions"]}
            for missing in sorted(api_versions - set(packument.get("versions", {}))):
                state["problems"].append(f"npm {name}@{missing} listed by the API but absent from the packument")
            for version, meta in sorted(packument.get("versions", {}).items(), key=lambda kv: semver_key(kv[0])):
                dist = meta.get("dist", {})
                target = c.path("npm", safe, f"{safe}-{version}.tgz")
                key = npm_unit_key(name, version)
                data, ok = self._obtain(target, dist.get("tarball", ""), self.src_npm_headers(),
                                        lambda d, dist=dist: self._check_npm_integrity(d, dist))
                unit = {"name": name, "version": version, "file": str(target.relative_to(c.workdir)),
                        "source_integrity_ok": ok, "integrity_failed": False,
                        "time": (packument.get("time") or {}).get(version)}
                if ok is False:
                    unit["integrity_failed"], unit["file"] = True, None
                    state["problems"].append(f"{key}: tarball does not match dist.integrity/shasum of the source (quarantined)")
                elif data is None:
                    state["problems"].append(f"{key}: tarball not found")
                    state["npm"].pop(key, None)
                    continue
                state["npm"][key] = unit
                self.log(f"  downloaded {key}" + (" INTEGRITY FAILED" if unit["integrity_failed"] else ""))

    @staticmethod
    def _check_npm_integrity(data: bytes, dist: dict) -> bool | None:
        integrity = dist.get("integrity", "")
        if integrity.startswith("sha512-"):
            return base64.b64encode(hashlib.sha512(data).digest()).decode() == integrity[7:]
        if integrity.startswith("sha256-"):
            return base64.b64encode(hashlib.sha256(data).digest()).decode() == integrity[7:]
        if dist.get("shasum"):
            return hashlib.sha1(data).hexdigest() == dist["shasum"]
        return None

    # ------------------------------------------------------------------ manifest
    def manifest(self) -> dict:
        c = self.cfg
        dl = read_json(c.path("downloads.json"))
        if dl is None:
            raise MigrationError("no downloads.json; run `download` first")
        previous = read_json(c.path("manifest.json"), {"maven": [], "npm": []})
        cache: dict[str, dict] = {}
        for unit in previous.get("maven", []):
            for f in unit["files"]:
                cache[f["path"]] = f
        for unit in previous.get("npm", []):
            if unit.get("file"):
                cache[unit["file"]["path"]] = unit["file"]

        def describe(rel: str) -> dict:
            p = c.path(rel)
            st = p.stat()
            old = cache.get(rel)
            if old and old.get("size") == st.st_size and old.get("mtime_ns") == st.st_mtime_ns:
                return old
            return {"path": rel, "size": st.st_size, "mtime_ns": st.st_mtime_ns, "sha256": sha256_file(p)}

        maven = []
        for key, u in sorted(dl["maven"].items(), key=lambda kv: (kv[1]["group"], kv[1]["artifact"], semver_key(kv[1]["version"]))):
            files = []
            for name in sorted(u["files"]):
                f = describe(f"{u['dir']}/{name}")
                files.append({**f, "name": name, "source_sha1_ok": u["files"][name]["sha1_ok"]})
            maven.append({"key": key, "group": u["group"], "artifact": u["artifact"], "version": u["version"],
                          "packaging": u["packaging"], "files": files,
                          "integrity_failed": u.get("integrity_failed", [])})
        npm_units = []
        tags_by_package: dict[str, dict] = {}
        for key, u in sorted(dl["npm"].items(), key=lambda kv: (kv[1]["name"], semver_key(kv[1]["version"]))):
            safe = u["name"].lstrip("@").replace("/", "-")
            if u["name"] not in tags_by_package:
                pk = read_json(c.path("npm", safe, "packument.json"), {})
                tags_by_package[u["name"]] = pk.get("dist-tags", {})
            if u.get("integrity_failed"):
                npm_units.append({"key": key, "name": u["name"], "version": u["version"], "file": None, "integrity": None,
                                  "source_integrity_ok": False, "integrity_failed": True})
                continue
            f = describe(u["file"])
            f["name"] = Path(u["file"]).name
            npm_units.append({"key": key, "name": u["name"], "version": u["version"], "file": f,
                              "integrity": npm_integrity(f["sha256"]), "source_integrity_ok": u["source_integrity_ok"],
                              "integrity_failed": False})
        manifest = {"schema": 1, "created": now(), "source": f"{c.org}/{c.repo}", "maven": maven, "npm": npm_units,
                    "npm_dist_tags": tags_by_package, "problems": dl["problems"]}
        write_json(c.path("manifest.json"), manifest)
        n_files = sum(len(u["files"]) for u in maven) + sum(1 for u in npm_units if u["file"])
        self.log(f"manifest: {len(maven)} Maven versions, {len(npm_units)} npm versions, {n_files} files hashed")
        return manifest

    def load_manifest(self) -> dict:
        m = read_json(self.cfg.path("manifest.json"))
        if m is None:
            raise MigrationError("no manifest.json; run `manifest` first")
        return m

    # ------------------------------------------------------------------ target access
    def _remember(self, token: str) -> str:
        self._secrets.add(token)
        return token

    def _clean(self, text: str) -> str:
        for secret in self._secrets | ({self.cfg.token} if self.cfg.token else set()):
            text = text.replace(secret, "***")
        return text

    def _read_token(self, renew: bool = False) -> str:
        if self.cfg.token:
            return self.cfg.token
        if self.cfg.login:
            if self._pull is None or renew:
                self.log("login: a pull token is needed; approve it in the browser (the link is printed by sreg)")
                self._pull = self._remember(self.sreg.login())
            return self._pull
        raise MigrationError("no credential: set REGISTRY_TOKEN / --token (project:secret, read grants), or use --login")

    def _target_headers(self) -> dict:
        return {"Authorization": f"Bearer {self._read_token()}"}

    def _target_get(self, url: str) -> tuple[int, bytes]:
        status, body = self.http.get(url, self._target_headers())
        if status == 401 and not self.cfg.token and self.cfg.login:  # the 1 h pull token expired: sign in once more
            self._read_token(renew=True)
            status, body = self.http.get(url, self._target_headers())
        if status == 401:
            hint = ("the token is invalid or expired (a pull token from `sreg login` lives 1 h, 24 h with extended validity): "
                    "re-run `eval \"$(sreg login)\"` (tick extended validity) or use --login")
            raise MigrationError(f"registry refused the credential (HTTP 401) for {url}: {hint}")
        if status == 403:
            raise MigrationError(f"registry refused the credential (HTTP 403) for {url}: it needs a READ grant")
        return status, body

    def remote_maven_sha(self, group: str, artifact: str, version: str, filename: str) -> str | None:
        url = f"{self.cfg.registry.rstrip('/')}/maven/{group_path(group)}/{artifact}/{version}/{filename}.sha256"
        status, body = self._target_get(url)
        if status == 404:
            return None
        if status != 200:
            raise MigrationError(f"GET {url} -> HTTP {status}")
        return body.decode().strip().split()[0].lower()

    def remote_packument(self, name: str) -> dict | None:
        if name not in self._packuments:
            status, body = self._target_get(f"{self.cfg.registry.rstrip('/')}/npm/{name}")
            if status == 404:
                self._packuments[name] = None
            elif status == 200:
                self._packuments[name] = json.loads(body)
            else:
                raise MigrationError(f"packument {name} -> HTTP {status}")
        return self._packuments[name]

    # ------------------------------------------------------------------ plan
    def classify_maven(self, unit: dict) -> tuple[str, list[str]]:
        """('new' | 'identical' | 'conflict' | 'unsupported' | 'integrity_failed', details)"""
        if unit.get("integrity_failed"):
            return "integrity_failed", [f"source checksum failed for: {', '.join(unit['integrity_failed'])}"]
        if unit["version"].endswith("-SNAPSHOT"):
            return "unsupported", ["SNAPSHOT versions are rejected by the registry"]
        if not re.fullmatch(r"[A-Za-z0-9._+-]{1,128}", unit["version"]):
            return "unsupported", ["version has characters the registry rejects"]
        pom = next(f for f in unit["files"] if f["name"].endswith(".pom"))
        if self.remote_maven_sha(unit["group"], unit["artifact"], unit["version"], pom["name"]) is None:
            return "new", []
        details = []
        for f in unit["files"]:
            remote = self.remote_maven_sha(unit["group"], unit["artifact"], unit["version"], f["name"])
            if remote is None:
                details.append(f"{f['name']}: missing in the registry")
            elif remote != f["sha256"]:
                details.append(f"{f['name']}: sha256 differs (source {f['sha256'][:12]}..., registry {remote[:12]}...)")
        return ("conflict", details) if details else ("identical", [])

    def classify_npm(self, unit: dict) -> tuple[str, list[str]]:
        if unit.get("integrity_failed"):
            return "integrity_failed", ["tarball failed the source integrity check"]
        if "+" in unit["version"] or parse_semver(unit["version"]) is None:
            return "unsupported", ["registry accepts only semver versions without build metadata"]
        doc = self.remote_packument(unit["name"])
        entry = (doc or {}).get("versions", {}).get(unit["version"])
        if entry is None:
            return "new", []
        remote = entry.get("dist", {}).get("integrity")
        if remote == unit["integrity"]:
            return "identical", []
        return "conflict", [f"dist.integrity differs (source {unit['integrity'][:20]}..., registry {str(remote)[:20]}...)"]

    def plan(self) -> list[dict]:
        m = self.load_manifest()
        rows = []
        for u in m["maven"]:
            status, details = self.classify_maven(u)
            rows.append({"key": u["key"], "eco": "maven", "status": status, "details": details})
        by_pkg: dict[str, list[dict]] = {}
        for u in m["npm"]:
            by_pkg.setdefault(u["name"], []).append(u)
        for name, units in by_pkg.items():
            tags = m["npm_dist_tags"].get(name, {})
            for u in units:
                status, details = self.classify_npm(u)
                tag, lost = choose_tag(u["version"], tags)
                if tag is not None and not TAG_RE.match(tag):
                    status, details = "unsupported", details + [f"dist-tag {tag!r} is not accepted by the registry"]
                if lost:
                    details = details + [f"dist-tag(s) {', '.join(lost)} point here too but a version has one tag; verify will show them"]
                rows.append({"key": u["key"], "eco": "npm", "status": status, "details": details, "tag": tag})
            simulated = simulate_dist_tags({u["version"]: (choose_tag(u["version"], tags)[0] or
                                                           ("next" if is_prerelease(u["version"]) else "latest")) for u in units})
            for tag, version in sorted(tags.items()):
                if simulated.get(tag) != version:
                    rows.append({"key": f"npm:{name}#dist-tag:{tag}", "eco": "npm", "status": "warning",
                                 "details": [f"source {tag} -> {version}, the registry would serve {simulated.get(tag)}"]})
        counts: dict[str, int] = {}
        for r in rows:
            counts[r["status"]] = counts.get(r["status"], 0) + 1
        for r in rows:
            self.log(f"  {r['status']:11} {r['key']}" + (f"  tag={r['tag']}" if r.get("tag") else ""))
            for d in r["details"]:
                self.log(f"              - {d}")
        self.log("plan: " + ", ".join(f"{k}={v}" for k, v in sorted(counts.items())))
        write_json(self.cfg.path("plan.json"), {"created": now(), "rows": rows})
        return rows

    # ------------------------------------------------------------------ import
    def _state(self) -> dict:
        return read_json(self.cfg.path("state.json"), {"units": {}})

    def _record(self, state: dict, key: str, status: str, detail: str = "") -> None:
        state["units"][key] = {"status": status, "detail": detail, "at": now()}
        write_json(self.cfg.path("state.json"), state)

    def import_(self, dry_run: bool = False, sreg_dry_run: bool = False, skip_existing: bool = False) -> dict:
        m = self.load_manifest()
        state = self._state()
        done_states = ("published", "identical")
        stats: dict[str, int] = {}
        preview = dry_run or sreg_dry_run

        def bump(k):
            stats[k] = stats.get(k, 0) + 1

        # Pass 1: hash comparison with the registry; everything that is not "new" is settled here.
        work: list[_Work] = []
        for u in m["maven"]:
            key = u["key"]
            if state["units"].get(key, {}).get("status") in done_states and not preview:
                bump("already-done")
                continue
            status, details = self.classify_maven(u)
            if status != "new":
                self._finish_nonnew(state, key, status, details, preview, bump)
                continue
            work.append(_Work(key, f"maven:{u['group']}:{u['artifact']}@{u['version']}",
                              lambda u=u: self._maven_args(u), lambda u=u: self.classify_maven(u),
                              cleanup=lambda u=u: shutil.rmtree(self.cfg.path("stage", "maven", u["key"].replace(":", "_")), ignore_errors=True)))

        # npm: ascending semver per package, original dist-tag as --tag.
        by_pkg: dict[str, list[dict]] = {}
        for u in m["npm"]:
            by_pkg.setdefault(u["name"], []).append(u)
        for name in sorted(by_pkg):
            tags = m["npm_dist_tags"].get(name, {})
            for u in sorted(by_pkg[name], key=lambda x: semver_key(x["version"])):
                key = u["key"]
                if state["units"].get(key, {}).get("status") in done_states and not preview:
                    bump("already-done")
                    continue
                status, details = self.classify_npm(u)
                if status != "new":
                    self._finish_nonnew(state, key, status, details, preview, bump)
                    continue
                tag, _ = choose_tag(u["version"], tags)
                if tag is not None and not TAG_RE.match(tag):
                    self._finish_nonnew(state, key, "unsupported", [f"dist-tag {tag!r} not accepted"], preview, bump)
                    continue
                work.append(_Work(key, f"npm:{u['name']}@{u['version']}",
                                  lambda u=u, tag=tag: self._npm_args(u, tag), lambda u=u: self.classify_npm(u)))

        # Pass 2: publish. Static token: one stream. Login: batches, one browser-approved publish token each.
        if self.cfg.login:
            size = max(1, self.cfg.login_batch)
            batches = [part for i in range(0, len(work), size)
                       for part in split_for_budget(work[i:i + size], key=lambda w: w.spec)]
        else:
            batches = [work] if work else []
        queue = list(reversed(batches))
        total, number = len(batches), 0
        while queue:
            batch = queue.pop()
            number += 1
            provider = None
            if self.cfg.login:
                specs = [w.spec for w in batch]
                if dry_run:
                    self.log(f"  DRY-RUN batch {number}/{total}: sreg login " + " ".join(f"--publish {x}" for x in specs))
                else:
                    self.log(f"import: batch {number}/{total}: {len(batch)} version(s) need a publish token; "
                             "approve it in the browser (the link is printed by sreg), valid for 15 minutes")
                    try:
                        provider = _BatchToken(self, specs)
                    except LoginSessionError as e:
                        if len(batch) < 2:
                            raise
                        half = len(batch) // 2
                        self.log(f"import: the approval session for {len(batch)} version(s) was refused ({e}); "
                                 f"retrying as {half} + {len(batch) - half}")
                        queue.extend([batch[half:], batch[:half]])
                        total += 1
                        number -= 1
                        continue
            for index, w in enumerate(batch):
                if provider:
                    provider.pos = index
                self._publish(state, w, skip_existing, sreg_dry_run, dry_run, bump, provider)
        self.log("import: " + ", ".join(f"{k}={v}" for k, v in sorted(stats.items())))
        return stats

    def _maven_args(self, u: dict) -> list[str]:
        """Builds a fresh Maven-2 tree without checksum files for one artifact version."""
        stage = self.cfg.path("stage", "maven", u["key"].replace(":", "_"))
        if stage.exists():
            shutil.rmtree(stage)
        vdir = stage / group_path(u["group"]) / u["artifact"] / u["version"]
        vdir.mkdir(parents=True)
        for f in u["files"]:
            if f["name"].endswith(CHECKSUM_SUFFIXES) or f["name"].startswith("maven-metadata"):
                continue
            shutil.copy2(self.cfg.path(f["path"]), vdir / f["name"])
        return ["maven", "publish", "--from-dir", str(stage), "--coords", f"{u['group']}:{u['artifact']}",
                "--version", u["version"]]

    def _npm_args(self, u: dict, tag: str | None) -> list[str]:
        args = ["npm", "publish", "--archive", str(self.cfg.path(u["file"]["path"]))]
        return args + ["--tag", tag] if tag else args

    def _finish_nonnew(self, state, key, status, details, preview, bump) -> None:
        if status == "identical":
            self.log(f"  identical (already in the registry): {key}")
            if not preview:
                self._record(state, key, "identical")
            bump("identical")
        elif status == "conflict":
            self.log(f"  CONFLICT, not touched: {key}: {'; '.join(details)}")
            if not preview:
                self._record(state, key, "conflict", "; ".join(details))
            bump("conflict")
        elif status == "integrity_failed":
            self.log(f"  INTEGRITY FAILED, refused: {key}: {'; '.join(details)} (re-run `download`, then `manifest`)")
            if not preview:
                self._record(state, key, "integrity_failed", "; ".join(details))
            bump("integrity_failed")
        else:
            self.log(f"  unsupported, skipped: {key}: {'; '.join(details)}")
            if not preview:
                self._record(state, key, "unsupported", "; ".join(details))
            bump("unsupported")

    def _sreg_run(self, args, token: str | None) -> tuple[int, str]:
        return self.sreg.run(args) if token is None else self.sreg.run(args, token=token)

    def _wait_visible(self, recheck):
        """Registry propagation: a version just published may take about a minute to show up. Polls `recheck`
        (bounded by settle_timeout) while it still says `new`; any other answer returns at once."""
        deadline = self.monotonic() + self.cfg.settle_timeout
        while True:
            self._packuments.clear()
            status, details = recheck()
            if status != "new" or self.monotonic() >= deadline:
                return status, details
            self.log(f"    not visible in the registry yet, waiting {self.cfg.settle_interval:g}s "
                     f"(propagation, up to {self.cfg.settle_timeout:g}s)")
            self.sleep(self.cfg.settle_interval)

    def _publish(self, state, w, skip_existing, sreg_dry_run, dry_run, bump, provider=None) -> None:
        key = w.key
        args = w.build()
        if skip_existing:
            args = args + ["--skip-existing"]
        if sreg_dry_run:
            args = args + ["--dry-run"]
        if dry_run:
            self.log(f"  DRY-RUN sreg {' '.join(args)}")
            bump("would-publish")
            w.finish()
            return
        try:
            rc, out = self._sreg_run(args, provider.token if provider else None)
            if provider and rc not in (0, 2) and AUTH_ERROR_RE.search(out) and provider.renew_allowed():
                self.log(f"    publish token no longer accepted ({key}); requesting a new one for the rest of the batch")
                provider.renew()
                rc, out = self._sreg_run(args, provider.token)
        finally:
            w.finish()
            self._packuments.clear()  # cached packuments predate this publish attempt
        out = self._clean(out)
        if sreg_dry_run:
            self.log(f"  sreg dry-run {'ok' if rc == 0 else 'FAILED'}: {key}" + ("" if rc == 0 else f": {out.strip()[-300:]}"))
            bump("sreg-dry-run-ok" if rc == 0 else "failed")
            return
        if rc == 0 and "skipping" not in out.lower():
            self._record(state, key, "published")
            self.log(f"  published {key}")
            bump("published")
            return
        if rc in (0, 2):  # exists: never trust, compare content
            status, details = self._wait_visible(w.recheck)
            if status == "new":
                self._record(state, key, "failed", f"sreg exited {rc} but the version is not in the registry: {out.strip()[-400:]}")
                self.log(f"  FAILED {key} (sreg exit {rc}, version not found afterwards): {out.strip()[-300:]}")
                bump("failed")
                return
            if status == "identical":
                self._record(state, key, "identical")
                self.log(f"  already present with identical content: {key}")
                bump("identical")
                return
            self._record(state, key, "conflict", "; ".join(details) or "exists with different content")
            self.log(f"  CONFLICT after publish attempt: {key}: {'; '.join(details)}")
            bump("conflict")
            return
        self._record(state, key, "failed", out.strip()[-500:])
        self.log(f"  FAILED {key} (sreg exit {rc}): {out.strip()[-300:]}")
        bump("failed")

    # ------------------------------------------------------------------ verify
    def verify(self, deep: bool = False) -> dict:
        """Compares manifest and registry. Problems that only say "not visible" (404, version missing) may be
        registry propagation after an import, so the check is repeated for up to settle_timeout; a content
        difference (sha256, integrity, tarball) is final at once."""
        deadline = self.monotonic() + self.cfg.settle_timeout
        while True:
            self._packuments.clear()
            results, transient = self._verify_once(deep)
            if not results["problems"] or not all(transient) or self.monotonic() >= deadline:
                break
            self.log(f"  {len(results['problems'])} item(s) not visible yet, checking again in {self.cfg.settle_interval:g}s "
                     f"(propagation, up to {self.cfg.settle_timeout:g}s)")
            self.sleep(self.cfg.settle_interval)
        for note in results.pop("notes", []):
            self.log(note)
        for msg in results["problems"]:
            self.log(f"  MISMATCH {msg}")
        write_json(self.cfg.path("verify.json"), results)
        self.log(f"verify: {results['ok']} unit(s) identical, {len(results['problems'])} problem(s)")
        return results

    def _verify_once(self, deep: bool) -> tuple[dict, list[bool]]:
        m = self.load_manifest()
        results: dict = {"created": now(), "problems": [], "ok": 0}
        transient: list[bool] = []

        def problem(msg, maybe_propagation=False):
            results["problems"].append(msg)
            transient.append(maybe_propagation)

        for u in m["maven"]:
            if u.get("integrity_failed"):
                problem(f"{u['key']}: source integrity check failed, not migrated")
                continue
            if u["version"].endswith("-SNAPSHOT"):
                continue
            unit_ok = True
            for f in u["files"]:
                remote = self.remote_maven_sha(u["group"], u["artifact"], u["version"], f["name"])
                if remote is None:
                    problem(f"{u['key']}: {f['name']} missing in the registry", True)
                    unit_ok = False
                elif remote != f["sha256"]:
                    problem(f"{u['key']}: {f['name']} sha256 differs")
                    unit_ok = False
            results["ok"] += unit_ok
        # Maven: all versions listed in the generated maven-metadata.xml
        maven_versions: dict[tuple[str, str], set[str]] = {}
        for u in m["maven"]:
            if not u["version"].endswith("-SNAPSHOT") and not u.get("integrity_failed"):
                maven_versions.setdefault((u["group"], u["artifact"]), set()).add(u["version"])
        for (group, artifact), versions in sorted(maven_versions.items()):
            status, body = self._target_get(f"{self.cfg.registry.rstrip('/')}/maven/{group_path(group)}/{artifact}/maven-metadata.xml")
            if status != 200:
                problem(f"maven:{group}:{artifact}: maven-metadata.xml not available (HTTP {status})", status == 404)
                continue
            listed = {el.text for el in ET.fromstring(body).iter("version")}
            for v in sorted(versions - listed, key=semver_key):
                problem(f"maven:{group}:{artifact}: version {v} not listed in maven-metadata.xml (yanked or missing)", True)
        by_pkg: dict[str, list[dict]] = {}
        for u in m["npm"]:
            by_pkg.setdefault(u["name"], []).append(u)
        for name, units in sorted(by_pkg.items()):
            self._packuments.pop(name, None)
            doc = self.remote_packument(name)
            if doc is None:
                problem(f"npm:{name}: package missing in the registry", True)
                continue
            for u in units:
                if u.get("integrity_failed"):
                    problem(f"{u['key']}: source integrity check failed, not migrated")
                    continue
                if "+" in u["version"]:
                    continue
                entry = doc.get("versions", {}).get(u["version"])
                if entry is None:
                    problem(f"{u['key']}: version missing in the registry", True)
                    continue
                if entry.get("dist", {}).get("integrity") != u["integrity"]:
                    problem(f"{u['key']}: dist.integrity differs")
                    continue
                if deep:
                    status, data = self.http.get(entry["dist"]["tarball"], self._target_headers())
                    if status != 200 or hashlib.sha256(data).hexdigest() != u["file"]["sha256"]:
                        problem(f"{u['key']}: downloaded tarball differs (HTTP {status})")
                        continue
                results["ok"] += 1
            source_tags = m["npm_dist_tags"].get(name, {})
            remote_tags = doc.get("dist-tags", {})
            for tag, version in sorted(source_tags.items()):
                if remote_tags.get(tag) != version:
                    problem(f"npm:{name}: dist-tag {tag} is {remote_tags.get(tag)!r} in the registry, {version!r} in the source", True)
            for tag in sorted(set(remote_tags) - set(source_tags)):
                results.setdefault("notes", []).append(f"  note: npm:{name}: extra dist-tag {tag} -> {remote_tags[tag]} (derived by the registry)")
        return results, transient

    # ------------------------------------------------------------------ report
    def report(self) -> str:
        c = self.cfg
        inv = read_json(c.path("inventory.json"), {"maven": [], "npm": [], "warnings": []})
        m = read_json(c.path("manifest.json"), {"maven": [], "npm": [], "problems": []})
        state = self._state()["units"]
        ver = read_json(c.path("verify.json"))
        n_maven = sum(len(p["versions"]) for p in inv["maven"])
        n_npm = sum(len(p["versions"]) for p in inv["npm"])
        counts: dict[str, int] = {}
        for s in state.values():
            counts[s["status"]] = counts.get(s["status"], 0) + 1
        total_units = len(m["maven"]) + len(m["npm"])
        out = [f"# Raport migracji paczek do Serverless Registry", "",
               f"- Źródło: GitHub Packages `{c.org}/{c.repo}`", f"- Cel: {c.registry}",
               f"- Wygenerowano: {now()}", "", "## Kompletność", "",
               "| Ekosystem | Paczki | Wersje (inwentaryzacja) | Wersje w manifeście | Wg planu (§16.1) |", "|---|---:|---:|---:|---|",
               f"| Maven | {len(inv['maven'])} | {n_maven} | {len(m['maven'])} | {EXPECTED_BY_PLAN['maven'][0]} paczek / {EXPECTED_BY_PLAN['maven'][1]} wersji |",
               f"| npm | {len(inv['npm'])} | {n_npm} | {len(m['npm'])} | {EXPECTED_BY_PLAN['npm'][0]} paczek / {EXPECTED_BY_PLAN['npm'][1]} wersji |",
               f"| **Razem** | {len(inv['maven']) + len(inv['npm'])} | {n_maven + n_npm} | {total_units} | 25 paczek / 200 wersji |", "",
               "Różnice względem liczb z planu oznaczają paczki lub wersje dodane po inwentaryzacji planu.", "",
               "## Stan importu", ""]
        out += ["| Status | Liczba |", "|---|---:|"] + [f"| {k} | {v} |" for k, v in sorted(counts.items())]
        pending = total_units - len(state)
        out += [f"| jeszcze nie przetworzone | {pending} |", ""]
        bad = {k: v for k, v in state.items() if v["status"] in ("conflict", "failed", "unsupported", "integrity_failed")}
        for u in m["maven"] + m["npm"]:  # also visible before any import/plan has recorded state
            if u.get("integrity_failed") and u["key"] not in bad:
                bad[u["key"]] = {"status": "integrity_failed", "detail": "suma kontrolna źródła niezgodna; plik w kwarantannie"}
        out += ["## Wymagają uwagi", ""]
        out += [f"- `{k}` — **{v['status']}**: {v['detail']}" for k, v in sorted(bad.items())] or ["Brak."]
        out += ["", "## Problemy z pobieraniem", ""]
        out += [f"- {p}" for p in m.get("problems", [])] or ["Brak."]
        out += ["", "## Ostrzeżenia inwentaryzacji", ""] + ([f"- {w}" for w in inv.get("warnings", [])] or ["Brak."])
        out += ["", "## Weryfikacja źródło ↔ rejestr", ""]
        if ver is None:
            out += ["Nie uruchomiono `verify`."]
        else:
            out += [f"Wykonano: {ver['created']}. Zgodnych jednostek: **{ver['ok']}**, niezgodności: **{len(ver['problems'])}**.", ""]
            out += [f"- {p}" for p in ver["problems"]]
        out += ["", "## Paczki Maven", "", "| Artefakt | Wersje | Pliki |", "|---|---:|---:|"]
        agg: dict[str, list] = {}
        for u in m["maven"]:
            agg.setdefault(f"{u['group']}:{u['artifact']}", []).append(u)
        out += [f"| `{k}` | {len(v)} | {sum(len(x['files']) for x in v)} |" for k, v in sorted(agg.items())]
        out += ["", "## Paczki npm", "", "| Paczka | Wersje | Tagi źródła |", "|---|---:|---|"]
        aggn: dict[str, int] = {}
        for u in m["npm"]:
            aggn[u["name"]] = aggn.get(u["name"], 0) + 1
        out += [f"| `{k}` | {v} | {', '.join(f'{t}={x}' for t, x in sorted(m['npm_dist_tags'].get(k, {}).items()))} |"
                for k, v in sorted(aggn.items())]
        text = "\n".join(out) + "\n"
        c.path("report.md").write_text(text, encoding="utf-8")
        self.log(f"report: {c.path('report.md')}")
        return text


# --------------------------------------------------------------------------------------- CLI


def build_parser() -> argparse.ArgumentParser:
    common = argparse.ArgumentParser(add_help=False)
    common.add_argument("--workdir", type=Path, default=Path("migration-work"))
    common.add_argument("--org", default="kduma-autoid")
    common.add_argument("--repo", default="android-hal-service")
    common.add_argument("--owner-type", choices=["orgs", "users"], default="orgs")
    common.add_argument("--registry", default=os.environ.get("REGISTRY_URL") or DEFAULT_REGISTRY)
    common.add_argument("--token", default=os.environ.get("REGISTRY_TOKEN"), help="project:secret (default $REGISTRY_TOKEN)")
    common.add_argument("--sreg", default="sreg", help="sreg binary")
    common.add_argument("--login", action="store_true",
                        help="no static key: read with a pull token from `sreg login` (unless --token/REGISTRY_TOKEN is set) and "
                             "publish with browser-approved publish tokens (`sreg login --publish ...`, see --login-batch)")
    common.add_argument("--settle-timeout", type=float, default=180,
                        help="seconds to wait for just-published versions to become visible (registry propagation, default 180)")
    p = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    sub = p.add_subparsers(dest="command", required=True)
    for name in ("inventory", "manifest", "plan", "report"):
        sub.add_parser(name, parents=[common])
    d = sub.add_parser("download", parents=[common])
    d.add_argument("--classifier", action="append", default=[], help="extra Maven classifier to probe (repeatable)")
    i = sub.add_parser("import", parents=[common])
    i.add_argument("--dry-run", action="store_true", help="print the sreg commands; do not run sreg")
    i.add_argument("--sreg-dry-run", action="store_true", help="run `sreg --dry-run` (registry validates, nothing stored)")
    i.add_argument("--login-batch", type=int, default=20,
                   help="versions per publish-token approval with --login (default 20 = the registry default; the approval "
                        "URL is limited to 8000 characters, so about 40-50 is the practical maximum even when "
                        "MAX_PUBLISH_SCOPES is higher; a refused session is retried with half the batch)")
    i.add_argument("--skip-existing", action="store_true", help="pass --skip-existing to sreg (after the hash comparison)")
    v = sub.add_parser("verify", parents=[common])
    v.add_argument("--deep", action="store_true", help="also download every target npm tarball and compare it")
    return p


def main(argv=None, gh=None, http=None, sreg=None, log=print) -> int:
    args = build_parser().parse_args(argv)
    cfg = Config(workdir=args.workdir, org=args.org, repo=args.repo, owner_type=args.owner_type,
                 registry=args.registry, token=args.token or None, log=log,
                 login=args.login, login_batch=getattr(args, "login_batch", 20), settle_timeout=args.settle_timeout,
                 extra_classifiers=getattr(args, "classifier", []))
    cfg.workdir.mkdir(parents=True, exist_ok=True)
    mig = Migrator(cfg, gh or Gh(), http or Http(), sreg or Sreg(args.sreg, args.registry, args.token or None))
    try:
        if args.command == "inventory":
            mig.inventory()
        elif args.command == "download":
            return 1 if mig.download()["problems"] else 0
        elif args.command == "manifest":
            mig.manifest()
        elif args.command == "plan":
            rows = mig.plan()
            return 1 if any(r["status"] in ("conflict", "integrity_failed") for r in rows) else 0
        elif args.command == "import":
            stats = mig.import_(args.dry_run, args.sreg_dry_run, args.skip_existing)
            return 1 if stats.get("failed") or stats.get("conflict") or stats.get("integrity_failed") else 0
        elif args.command == "verify":
            return 1 if mig.verify(args.deep)["problems"] else 0
        elif args.command == "report":
            mig.report()
    except MigrationError as e:
        log(f"ERROR: {e}")
        return 2
    return 0


if __name__ == "__main__":
    sys.exit(main())

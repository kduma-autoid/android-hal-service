#!/usr/bin/env python3
"""Pre-switch verification of the HAL packages in the Serverless Registry (plan 16.2, 18.5).

Read-only: only GET requests. Python 3 standard library only.

  verify_registry.py maven [--staging DIR] [--version V]
  verify_registry.py npm   [--workspace DIR] [--pack-dir DIR]
  verify_registry.py generic --apk-dir DIR [--version V] (compare each application manifest to its signed APKs)
  verify_registry.py nuget [--version V] [--pack-dir DIR] (download and compare the .NET SDK)
  verify_registry.py all   (maven + npm + NuGet for releases after 0.0.19)
  verify_registry.py check-staging --staging DIR (compare Maven publications to the Gradle module list, offline)
  verify_registry.py list  (print the required Maven group:artifact:version lines, no network)
  verify_registry.py token (print a fresh `_:gh.<jwt>` read token from the GitHub OIDC token; for Gradle/npm steps)

Maven: every required `dev.duma.android.hal*` artifact version must resolve (POM + main artifact) and, when a
local staging repository is given, every uploaded file must have the same SHA-256 in the registry. The POMs are
then walked: each `dev.duma.android.hal*` dependency (all scopes except test) must resolve too, and each other
dependency must exist on Google Maven or Maven Central (direct dependencies only; `--no-external` skips that).
npm: every public workspace package must be in the packument, its tarball must download (and match the local
`pnpm pack` tarball if `--pack-dir` is given), and every `@kduma-autoid/*` dependency range must be satisfiable.

Authentication (`--auth auto|token|oidc`, default auto): `--token` / REGISTRY_TOKEN (format project:secret) is sent
as `Authorization: Bearer`; without it, inside a GitHub Actions job with `id-token: write`, a GitHub OIDC token with the
registry URL as audience is exchanged into `<REGISTRY_OIDC_PROJECT or _>:gh.<jwt>` (no stored read secret). The ID token
lives only minutes: it is fetched lazily, renewed after ~4 minutes and once on an HTTP 401, and never printed.
Right after a publication versions may be invisible for up to ~1 minute (more with transitive grants): while the only
problems are "not visible yet" (404, version missing) the check is repeated every `--poll-interval` seconds for at
most `--settle-timeout`; a content mismatch (sha256, integrity) fails at once.
`--public` talks to the public read host (default https://hal-registry.duma.dev) WITHOUT any credentials,
which is the check "public packages are reachable without GitHub/registry credentials".
Exit code 0 = everything verified, 1 = problems found (all are listed), 2 = usage error.
"""
from __future__ import annotations

import argparse
import base64
import hashlib
import json
import os
import re
import subprocess
import sys
import time
import urllib.error
import urllib.parse
import urllib.request
import xml.etree.ElementTree as ET
from pathlib import Path

HAL_GROUP_PREFIX = "dev.duma.android.hal"
NPM_SCOPE_PREFIX = "@kduma-autoid/"
NUGET_ID = "KDuma.AutoId.Hal.Client"
DEFAULT_REGISTRY = "https://registry.caston.pl"
DEFAULT_PUBLIC = "https://hal-registry.duma.dev"
CHECKSUM_SUFFIXES = (".md5", ".sha1", ".sha256", ".sha512")
EXTERNAL_REPOS = ("https://dl.google.com/dl/android/maven2", "https://repo.maven.apache.org/maven2")


class _StripAuthOnRedirect(urllib.request.HTTPRedirectHandler):
    """Presigned storage URLs reject a foreign Authorization header, so drop it when the host changes."""

    def redirect_request(self, req, fp, code, msg, headers, newurl):
        new = super().redirect_request(req, fp, code, msg, headers, newurl)
        if new is not None and urllib.parse.urlsplit(newurl).netloc != urllib.parse.urlsplit(req.full_url).netloc:
            new.headers.pop("Authorization", None)
            new.unredirected_hdrs.pop("Authorization", None)
        return new


OIDC_MAX_AGE = 240  # seconds; GitHub ID tokens live only a few minutes


def mask(value: str, env=os.environ) -> None:
    """Ask the Actions runner to hide `value` in all later log lines (stderr, so `$(...)` does not swallow it)."""
    if env.get("GITHUB_ACTIONS") == "true":
        print(f"::add-mask::{value}", file=sys.stderr, flush=True)


OIDC_DIAG_CLAIMS = ("repository", "ref", "workflow_ref", "aud", "event_name")


class OidcToken:
    """`<project or _>:gh.<jwt>` read token from the GitHub Actions OIDC endpoint.

    The audience is the registry URL without a trailing slash, exactly what `sreg --oidc` (publish-maven.sh,
    publish-npm.sh) uses and what the Worker expects as its PUBLIC_URL."""

    def __init__(self, registry: str, project: str | None = None, env=None, fetch=None, clock=time.monotonic):
        self.env = os.environ if env is None else env
        self.audience = registry.rstrip("/")
        self.project = project or "_"
        self._fetch = fetch or self._fetch_http
        self._clock = clock
        self._token: str | None = None
        self._at = 0.0

    @staticmethod
    def available(env=None) -> bool:
        env = os.environ if env is None else env
        return bool(env.get("ACTIONS_ID_TOKEN_REQUEST_URL") and env.get("ACTIONS_ID_TOKEN_REQUEST_TOKEN"))

    def request_url(self) -> str:
        base = self.env["ACTIONS_ID_TOKEN_REQUEST_URL"]
        return f"{base}{'&' if '?' in base else '?'}audience={urllib.parse.quote(self.audience, safe='')}"

    def _fetch_http(self, url: str, headers: dict) -> bytes:
        req = urllib.request.Request(url, headers={"User-Agent": "hal-registry-verify", **headers})
        try:
            with urllib.request.urlopen(req, timeout=30) as resp:
                return resp.read()
        except urllib.error.HTTPError as e:
            raise RuntimeError(f"GitHub OIDC token request failed (HTTP {e.code}); is `permissions: id-token: write` set?") from None
        except urllib.error.URLError as e:
            raise RuntimeError(f"GitHub OIDC token request failed: {e.reason}") from None

    def refresh(self) -> str:
        body = self._fetch(self.request_url(), {"Authorization": f"bearer {self.env['ACTIONS_ID_TOKEN_REQUEST_TOKEN']}"})
        jwt = json.loads(body).get("value")
        if not jwt:
            raise RuntimeError("GitHub OIDC token response has no `value`")
        mask(jwt, self.env)
        self._token, self._at = f"{self.project}:gh.{jwt}", self._clock()
        mask(self._token, self.env)
        return self._token

    def claims(self) -> dict:
        """Non-secret claims of the current JWT (payload only; the token and its signature are never returned)."""
        if not self._token or ":gh." not in self._token:
            return {}
        try:
            payload = self._token.split(":gh.", 1)[1].split(".")[1]
            data = json.loads(base64.urlsafe_b64decode(payload + "=" * (-len(payload) % 4)))
        except (IndexError, ValueError):
            return {}
        return {k: data[k] for k in OIDC_DIAG_CLAIMS if k in data}

    def diagnose(self) -> str:
        c = self.claims()
        shown = ", ".join(f"{k}={c.get(k, '?')}" for k in OIDC_DIAG_CLAIMS)
        return (f"registry answered 401 even with a fresh OIDC token; project={self.project!r}; token claims: {shown}. "
                "A `gh` entry of the credential must match these: repository, ref (or tag) and workflow_ref "
                "(e.g. main/verify-registry.yml with read, tags v*/build.yml with read+publish), and the "
                "audience must equal the registry URL without a trailing slash.")

    def token(self) -> str:
        if self._token is None or self._clock() - self._at > OIDC_MAX_AGE:
            return self.refresh()
        return self._token


class Http:
    """GET helper; `get` returns (status, body) and never raises on HTTP errors.

    Credentials: a static `token`, or an `oidc` provider (OidcToken-like: token(), refresh()) whose token is
    renewed once when the registry answers 401."""

    def __init__(self, token: str | None = None, timeout: int = 60, oidc=None, diag=None):
        self.token = token
        self.oidc = oidc
        self.diag = diag or (lambda m: print(f"verify_registry: {m}", file=sys.stderr))
        self._diagnosed = False
        self.timeout = timeout
        self._opener = urllib.request.build_opener(_StripAuthOnRedirect)

    def _send(self, url: str, headers: dict) -> tuple[int, bytes]:
        req = urllib.request.Request(url, headers=headers)
        try:
            with self._opener.open(req, timeout=self.timeout) as resp:
                return resp.status, resp.read()
        except urllib.error.HTTPError as e:
            return e.code, e.read() if e.fp else b""
        except urllib.error.URLError as e:
            return 0, str(e.reason).encode()

    def get(self, url: str, auth: bool = True) -> tuple[int, bytes]:
        headers = {"User-Agent": "hal-registry-verify"}
        if auth and self.oidc:
            headers["Authorization"] = f"Bearer {self.oidc.token()}"
        elif auth and self.token:
            headers["Authorization"] = f"Bearer {self.token}"
        status, body = self._send(url, headers)
        if status == 401 and auth and self.oidc:
            headers["Authorization"] = f"Bearer {self.oidc.refresh()}"
            status, body = self._send(url, headers)
            if status == 401 and not self._diagnosed:
                self._diagnosed = True
                self.diag(self.oidc.diagnose())
        return status, body


def sha256_file(path: Path) -> str:
    h = hashlib.sha256()
    with path.open("rb") as f:
        for chunk in iter(lambda: f.read(1 << 20), b""):
            h.update(chunk)
    return h.hexdigest()


# --------------------------------------------------------------------------------------- Maven


def parse_pom(text: bytes) -> dict:
    """Return {'packaging', 'deps': [(group, artifact, version, scope, optional)], 'has_parent'} of a POM."""
    root = ET.fromstring(text)
    ns = {"m": root.tag[1:root.tag.index("}")]} if root.tag.startswith("{") else {}
    q = (lambda n: f"m:{n}") if ns else (lambda n: n)

    def find_text(el, name):
        child = el.find(q(name), ns)
        return child.text.strip() if child is not None and child.text else None

    deps = []
    for dep in root.findall(f"{q('dependencies')}/{q('dependency')}", ns):
        deps.append((find_text(dep, "groupId"), find_text(dep, "artifactId"), find_text(dep, "version"),
                     find_text(dep, "scope") or "compile", (find_text(dep, "optional") or "false") == "true"))
    return {"packaging": find_text(root, "packaging") or "jar", "deps": deps,
            "has_parent": root.find(q("parent"), ns) is not None}


def gav_path(group: str, artifact: str, version: str) -> str:
    return f"{group.replace('.', '/')}/{artifact}/{version}"


def discover_staging(staging: Path) -> list[tuple[str, str, str]]:
    found = []
    for pom in sorted(staging.rglob("*.pom")):
        version_dir = pom.parent
        artifact_dir = version_dir.parent
        group = ".".join(artifact_dir.parent.relative_to(staging).parts)
        found.append((group, artifact_dir.name, version_dir.name))
    return found


def discover_repo(root: Path, version: str, *, staging=False) -> list[tuple[str, str, str]]:
    """Mirror shouldPublishLibrary for modules included in settings.gradle.kts."""
    modules = {}
    settings = (root / "settings.gradle.kts").read_text()
    # 0.0.18 is the first Serverless Registry release. Only explicitly opted-in
    # libraries were published then. Local staging always uses the current policy.
    plugin_default = staging or version != "0.0.18"
    for path in re.findall(r'^\s*include\("(:[^"]+)"\)', settings, re.M):
        if path.startswith(":service:transport:"):
            continue
        directory = root.joinpath(*path[1:].split(":"))
        props = directory / "gradle.properties"
        flag = re.search(r"^\s*publishLibrary\s*=\s*(true|false)\s*$", props.read_text(), re.M) if props.exists() else None
        if flag:
            if flag.group(1) == "false":
                continue
        elif plugin_default and path.startswith(":plugins:"):
            build = (directory / "build.gradle.kts").read_text()
            if not re.search(r'libs\.plugins\.android\.library|com\.android\.library|java-library', build):
                continue
        else:
            continue
        if directory.name in modules:
            raise ValueError(f"duplicate Maven artifactId {directory.name}: {modules[directory.name]} and {path}")
        modules[directory.name] = path
    found = [(HAL_GROUP_PREFIX, name, version) for name in sorted(modules)]
    vendor = root / "vendor" / "build.gradle.kts"
    if vendor.exists():
        for m in re.finditer(r'artifactId\s*=\s*"([^"]+)",\s*version\s*=\s*"([^"]+)"', vendor.read_text()):
            found.append(("dev.duma.android.hal.vendor", m.group(1), m.group(2)))
    return found


def apk_labels(app_id: str, apk: Path, version: str) -> dict[str, str]:
    """Decode the Gradle flavors retained by the Collect APKs step in build.yml."""
    development = apk.name.endswith(f"-{version}-development.apk")
    stability = "development" if development else "stable"
    if app_id == "dev.duma.android.hal.service":
        suffix = f"-{version}-development.apk" if development else f"-{version}.apk"
        device = apk.name.removesuffix(suffix).rsplit("-", 1)[-1]
        if device not in ("generic", "sunmi"):
            raise ValueError(f"unknown HAL Service device flavor: {apk.name}")
        return {"device": device, "stability": stability}
    if app_id.startswith("dev.duma.android.hal.plugins."):
        return {"stability": stability}
    return {}


def apk_packages(directory: Path, version: str) -> dict[str, dict[Path, dict[str, str]]]:
    """A package follows the installed app across repository and Gradle module renames."""
    sdk = os.environ.get("ANDROID_HOME")
    aapt = str(Path(sdk) / "build-tools/37.0.0/aapt2") if sdk else "aapt2"
    packages: dict[str, dict[Path, dict[str, str]]] = {}
    for apk in sorted(directory.glob("*.apk")):
        if not apk.stat().st_size or not apk.name.endswith((f"-{version}.apk", f"-{version}-development.apk")):
            raise ValueError(f"empty APK or wrong version: {apk}")
        app_id = subprocess.check_output([aapt, "dump", "packagename", apk], text=True).strip()
        # Do not normalize IDs: distinct Android applications must never collide in the registry.
        if not re.fullmatch(r"[a-z][a-z0-9_]*(?:\.[a-z][a-z0-9_]*)+", app_id) or "__" in app_id:
            raise ValueError(f"invalid generic package identifier for {apk}: {app_id!r}")
        name = f"hal-service/{app_id}"
        files = packages.setdefault(name, {})
        labels = apk_labels(app_id, apk, version)
        if labels and labels in files.values():
            raise ValueError(f"ambiguous APK labels for {name}: {labels}")
        files[apk] = labels
        if len(files) > 64:
            raise ValueError(f"{name} exceeds the 64-file limit for one generic publication")
    if not packages:
        raise ValueError(f"no APKs in {directory}")
    return packages


class Verifier:
    def __init__(self, http, base_maven: str, base_npm: str, auth: bool, errors: list, log=print, external=True):
        self.http, self.maven, self.npm, self.auth = http, base_maven.rstrip("/"), base_npm.rstrip("/"), auth
        self.errors, self.log, self.external = errors, log, external
        self.transient: list[bool] = []  # parallel to errors added by this verifier: "may only be propagation lag"
        self._external_cache: dict = {}

    def fail(self, message: str, transient: bool = False) -> None:
        """`transient`: the problem is only "not visible (yet)" (404, version missing); a content mismatch never is."""
        self.errors.append(message)
        self.transient.append(transient)
        self.log(f"FAIL  {message}")

    # -- Maven
    def check_maven(self, artifacts, staging: Path | None) -> None:
        roots = set(artifacts)
        seen: set[tuple[str, str, str]] = set()
        queue = list(artifacts)
        while queue:
            gav = queue.pop(0)
            if gav in seen:
                continue
            seen.add(gav)
            queue.extend(self._check_gav(*gav, staging if gav in roots else None))

    def _check_gav(self, group, artifact, version, staging):
        base = f"{self.maven}/{gav_path(group, artifact, version)}/{artifact}-{version}"
        label = f"{group}:{artifact}:{version}"
        status, body = self.http.get(f"{base}.pom", self.auth)
        if status != 200:
            self.fail(f"{label}: POM not resolvable (HTTP {status})", status == 404)
            return []
        try:
            pom = parse_pom(body)
        except ET.ParseError as e:
            self.fail(f"{label}: POM is not valid XML ({e})")
            return []
        if pom["has_parent"] or b"${" in body:
            self.fail(f"{label}: POM is not an effective POM (parent or property reference)")
        if pom["packaging"] in ("jar", "aar"):
            status, _ = self.http.get(f"{base}.{pom['packaging']}.sha256", self.auth)
            if status != 200:
                self.fail(f"{label}: main artifact .{pom['packaging']} missing (HTTP {status})", status == 404)
        if staging is not None:
            vdir = staging / gav_path(group, artifact, version)
            for f in sorted(vdir.iterdir()):
                if f.suffix in CHECKSUM_SUFFIXES or not f.is_file():
                    continue
                status, remote = self.http.get(f"{self.maven}/{gav_path(group, artifact, version)}/{f.name}.sha256", self.auth)
                if status != 200:
                    self.fail(f"{label}: {f.name} not in registry (HTTP {status})", status == 404)
                elif remote.decode().split()[:1] != [sha256_file(f)]:
                    self.fail(f"{label}: {f.name} differs from the registry copy (sha256 mismatch)")
        self.log(f"ok    {label}")
        children = []
        for dgroup, dartifact, dversion, scope, optional in pom["deps"]:
            if scope == "test" or not dgroup or not dartifact:
                continue
            if not dversion:
                self.fail(f"{label}: dependency {dgroup}:{dartifact} has no version in the effective POM")
            elif dgroup.startswith(HAL_GROUP_PREFIX):
                children.append((dgroup, dartifact, dversion))
            elif self.external and not optional:
                self._check_external(label, dgroup, dartifact, dversion)
        return children

    def _check_external(self, owner, group, artifact, version):
        key = (group, artifact, version)
        if key in self._external_cache:
            return
        path = f"{gav_path(group, artifact, version)}/{artifact}-{version}.pom"
        statuses = [self.http.get(f"{repo}/{path}", False)[0] for repo in EXTERNAL_REPOS]
        if 200 in statuses:
            self._external_cache[key] = True
            return
        # A network failure (0), a 5xx or a rate limit says nothing about the artifact: retry within the settle window.
        flaky = any(st == 0 or st == 429 or st >= 500 for st in statuses)
        if not flaky:
            self._external_cache[key] = False
        self.fail(f"{owner}: external dependency {group}:{artifact}:{version} not found on Google Maven / Maven Central "
                  f"(HTTP {', '.join(map(str, statuses))})", flaky)

    def check_apks(self, registry: str, name: str, version: str,
                   local: dict[str, tuple[int, str, dict[str, str]]]) -> None:
        segment = urllib.parse.quote(name, safe="")
        status, body = self.http.get(f"{registry}/generic/{segment}/{version}", self.auth)
        if status != 200:
            self.fail(f"generic {name}@{version}: manifest unavailable (HTTP {status})", status == 404)
            return
        manifest = json.loads(body)
        if manifest.get("name") != name or manifest.get("version") != version:
            self.fail(f"generic {name}@{version}: unexpected package name or version")
            return
        files = manifest["files"]
        remote = {f["name"]: (f["size"], f["sha256"], f.get("labels", {})) for f in files}
        if len(remote) != len(files):
            self.fail(f"generic {name}@{version}: duplicate filenames in manifest")
        for filename in sorted(local.keys() | remote.keys()):
            if local.get(filename) != remote.get(filename):
                self.fail(f"generic {name}@{version}: {filename} missing, unexpected or different size/SHA-256/labels")
        if not self.errors:
            self.log(f"ok    generic {name}@{version}: {len(local)} matching APKs")

    def check_nuget(self, registry: str, version: str, pack_dir: Path | None) -> None:
        name = NUGET_ID.lower()
        label = f"NuGet {NUGET_ID}@{version}"
        base = f"{registry}/nuget/flat/{name}"
        status, body = self.http.get(f"{base}/index.json", self.auth)
        if status != 200:
            self.fail(f"{label}: index unavailable (HTTP {status})", status == 404)
            return
        if version not in json.loads(body).get("versions", []):
            self.fail(f"{label}: version missing in the registry", True)
            return
        status, data = self.http.get(f"{base}/{version}/{name}.{version}.nupkg", self.auth)
        if status != 200 or not data:
            self.fail(f"{label}: package unavailable (HTTP {status})", status == 404)
            return
        if pack_dir is not None:
            local = pack_dir / f"{NUGET_ID}.{version}.nupkg"
            if not local.is_file() or sha256_file(local) != hashlib.sha256(data).hexdigest():
                self.fail(f"{label}: missing local package or SHA-256 mismatch")
                return
        self.log(f"ok    {label}")

    # -- npm
    def check_npm(self, packages, pack_dir: Path | None) -> None:
        packuments: dict[str, dict | None] = {}

        def packument(name):
            if name not in packuments:
                status, body = self.http.get(f"{self.npm}/{name}", self.auth)
                packuments[name] = json.loads(body) if status == 200 else None
                if status != 200:
                    self.fail(f"{name}: packument not resolvable (HTTP {status})", status == 404)
            return packuments[name]

        for name, version in packages:
            doc = packument(name)
            if doc is None:
                continue
            entry = doc.get("versions", {}).get(version)
            if entry is None:
                self.fail(f"{name}@{version}: version missing in the registry", True)
                continue
            dist = entry.get("dist", {})
            tarball_url = dist.get("tarball")
            status, data = self.http.get(tarball_url, self.auth) if tarball_url else (0, b"")
            if status != 200:
                self.fail(f"{name}@{version}: tarball not downloadable (HTTP {status})", status == 404)
                continue
            integrity = "sha256-" + base64.b64encode(hashlib.sha256(data).digest()).decode()
            if dist.get("integrity") and dist["integrity"] != integrity:
                self.fail(f"{name}@{version}: downloaded tarball does not match dist.integrity")
            if pack_dir is not None:
                local = next(iter(sorted(pack_dir.rglob(f"{name[1:].replace('/', '-')}-{version}.tgz"))), None)
                if local is None:
                    self.fail(f"{name}@{version}: no local tarball found in {pack_dir}")
                elif "sha256-" + base64.b64encode(hashlib.sha256(local.read_bytes()).digest()).decode() != integrity:
                    self.fail(f"{name}@{version}: registry tarball differs from the locally packed one")
            for kind in ("dependencies", "optionalDependencies", "peerDependencies"):
                for dep, rng in (entry.get(kind) or {}).items():
                    if not dep.startswith(NPM_SCOPE_PREFIX):
                        continue
                    ddoc = packument(dep)
                    if ddoc is not None and not any(satisfies(v, rng) for v in ddoc.get("versions", {})):
                        self.fail(f"{name}@{version}: {kind} {dep}@{rng} is not satisfiable from the registry", True)
            self.log(f"ok    {name}@{version}")


# ----------------------------------------------------------------------------- semver (minimal)

_SEMVER = re.compile(r"^v?(\d+)(?:\.(\d+|[xX*]))?(?:\.(\d+|[xX*]))?(?:-([0-9A-Za-z.-]+))?(?:\+[0-9A-Za-z.-]+)?$")


def _parse(v: str):
    m = _SEMVER.match(v.strip())
    if not m:
        return None
    nums = [int(x) if x is not None and x not in ("x", "X", "*") else None for x in m.groups()[:3]]
    return nums, m.group(4)


def satisfies(version: str, rng: str) -> bool:
    """Exact versions, ^, ~, comparators, x-ranges, `*`/`latest`; spaces AND, `||` OR (simplified npm semver)."""
    rng = rng.strip()
    if rng in ("", "*", "latest", "x"):
        return True
    if "||" in rng:
        return any(satisfies(version, part) for part in rng.split("||"))
    tokens = rng.split()
    if len(tokens) > 1:
        return all(satisfies(version, t) for t in tokens)
    parsed = _parse(version)
    if parsed is None:
        return False
    vnums, vpre = parsed
    vtuple = tuple(n or 0 for n in vnums)
    m = re.match(r"^(\^|~|>=|<=|>|<|=)?\s*(.+)$", rng)
    op, target = m.group(1) or "=", m.group(2)
    tp = _parse(target)
    if tp is None:
        return False
    tnums, tpre = tp
    ttuple = tuple(n or 0 for n in tnums)
    if vpre and not tpre:
        return False  # a prerelease only satisfies a range that names a prerelease (npm semantics, simplified)
    if op == "=":
        if None in tnums:
            fixed = [n for n in tnums if n is not None]
            return list(vtuple[:len(fixed)]) == fixed
        return vtuple == ttuple and (vpre or "") == (tpre or "")
    if op == ">=":
        return vtuple >= ttuple
    if op == ">":
        return vtuple > ttuple
    if op == "<=":
        return vtuple <= ttuple
    if op == "<":
        return vtuple < ttuple
    if op == "~":
        upper = (ttuple[0], ttuple[1] + 1, 0) if tnums[1] is not None else (ttuple[0] + 1, 0, 0)
        return ttuple <= vtuple < upper
    if op == "^":
        if ttuple[0] > 0 or tnums[1] is None:
            upper = (ttuple[0] + 1, 0, 0)
        elif ttuple[1] > 0 or tnums[2] is None:
            upper = (0, ttuple[1] + 1, 0)
        else:
            upper = (0, 0, ttuple[2] + 1)
        return ttuple <= vtuple < upper
    return False


# ------------------------------------------------------------------------------------------- CLI


def read_project_version(root: Path) -> str:
    m = re.search(r"^projectVersion\s*=\s*(\S+)", (root / "gradle.properties").read_text(), re.M)
    if not m:
        raise SystemExit("projectVersion not found in gradle.properties")
    return m.group(1)


def workspace_packages(workspace: Path):
    out = []
    for manifest in sorted((workspace / "packages").glob("*/package.json")):
        pkg = json.loads(manifest.read_text())
        if pkg.get("private") is True:
            continue
        out.append((pkg["name"], pkg["version"]))
    return out


def build_parser() -> argparse.ArgumentParser:
    p = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    p.add_argument("target", choices=["maven", "npm", "nuget", "generic", "all", "list", "check-staging", "token"])
    p.add_argument("--registry", default=os.environ.get("REGISTRY_URL") or DEFAULT_REGISTRY)
    p.add_argument("--token", default=os.environ.get("REGISTRY_TOKEN"), help="project:secret (default $REGISTRY_TOKEN)")
    p.add_argument("--auth", choices=["auto", "token", "oidc"], default="auto",
                   help="auto: --token/$REGISTRY_TOKEN if set, else the GitHub Actions OIDC token; token / oidc force one")
    p.add_argument("--settle-timeout", type=float, default=180,
                   help="seconds to keep re-checking while the only problems are 'not visible yet' (default 180; 0 = no wait)")
    p.add_argument("--poll-interval", type=float, default=15, help="seconds between re-checks (default 15)")
    p.add_argument("--public", nargs="?", const=DEFAULT_PUBLIC, metavar="URL",
                   help="verify the public read host without credentials (default %s)" % DEFAULT_PUBLIC)
    p.add_argument("--staging", type=Path, help="local Maven staging repository (default: discover from the repo)")
    p.add_argument("--apk-dir", type=Path, help="signed APKs for generic verification")
    p.add_argument("--version", help="Maven, NuGet or generic version for discovery from the repo (default projectVersion)")
    p.add_argument("--workspace", type=Path, help="pnpm workspace root (default clients/ts)")
    p.add_argument("--pack-dir", type=Path, help="directory with locally packed tarballs or NuGet packages to compare against")
    p.add_argument("--group", action="append", default=[], help="only verify this exact groupId (repeatable; no prefix match)")
    p.add_argument("--no-external", action="store_true", help="do not check non-HAL dependencies on Google/Central")
    return p


def select_auth(args, env=None) -> str | None:
    """Resolved credential mode: 'token', 'oidc' or None (nothing usable)."""
    if args.auth == "token":
        return "token" if args.token else None
    if args.auth == "oidc":
        return "oidc" if OidcToken.available(env) else None
    if args.token:
        return "token"
    return "oidc" if OidcToken.available(env) else None


def main(argv=None, http=None, log=print, sleep=time.sleep, monotonic=time.monotonic, env=None) -> int:
    args = build_parser().parse_args(argv)
    root = Path(__file__).resolve().parents[2]
    if args.target == "generic" and not args.apk_dir:
        print("verify_registry: generic requires --apk-dir", file=sys.stderr)
        return 2
    if args.target == "check-staging":
        if not args.staging:
            print("verify_registry: check-staging requires --staging", file=sys.stderr)
            return 2
        expected = set(discover_repo(root, read_project_version(root), staging=True))
        staged = set(discover_staging(args.staging))
        for gav in sorted(expected - staged):
            log(f"missing publication: {':'.join(gav)}")
        for gav in sorted(staged - expected):
            log(f"unexpected publication: {':'.join(gav)}")
        return 0 if expected == staged and expected else 1
    if args.target == "list":  # one `group:artifact:version` per line (input for verify-gradle-resolution.sh)
        found = discover_staging(args.staging) if args.staging else discover_repo(root, args.version or read_project_version(root))
        found = [a for a in found if not args.group or a[0] in args.group]
        for group, artifact, version in found:
            log(f"{group}:{artifact}:{version}")
        return 0 if found else 1
    oidc = None
    if args.public and args.target != "token":
        base, auth = args.public.rstrip("/"), False
    else:
        mode = select_auth(args, env)
        if mode is None:
            hint = {"token": "no --token / REGISTRY_TOKEN", "oidc": "no GitHub Actions OIDC token (needs `permissions: id-token: write`)"}.get(
                args.auth, "no credentials (--token / REGISTRY_TOKEN, or a GitHub Actions job with `id-token: write`)")
            print(f"verify_registry: {hint}; use --public for the anonymous check", file=sys.stderr)
            return 2
        base, auth = args.registry.rstrip("/"), True
        if mode == "oidc":
            oidc = OidcToken(base, os.environ.get("REGISTRY_OIDC_PROJECT") if env is None else env.get("REGISTRY_OIDC_PROJECT"), env)
    if args.target == "token":  # a fresh read token for tools that do their own HTTP (Gradle, npm)
        try:
            log(oidc.refresh() if oidc else args.token)
        except RuntimeError as e:
            print(f"verify_registry: {e}", file=sys.stderr)
            return 1
        return 0
    http = http or Http(None if oidc else (args.token if auth else None), oidc=oidc)

    if args.target == "generic":
        version = args.version or read_project_version(root)
        try:
            packages_by_app = apk_packages(args.apk_dir, version)
        except (OSError, ValueError, subprocess.CalledProcessError) as error:
            print(f"verify_registry: {error}", file=sys.stderr)
            return 1
        # Compute hashes once, even if the registry needs time to propagate several packages.
        expected_apks = {name: {p.name: (p.stat().st_size, sha256_file(p), labels)
                                for p, labels in files.items()}
                         for name, files in packages_by_app.items()}

    def attempt(emit):
        errors: list[str] = []
        v = Verifier(http, f"{base}/maven", f"{base}/npm", auth, errors, emit, external=not args.no_external)
        if args.target in ("maven", "all"):
            if args.staging:
                artifacts = discover_staging(args.staging)
            else:
                artifacts = discover_repo(root, args.version or read_project_version(root))
            if args.group:
                artifacts = [a for a in artifacts if a[0] in args.group]
            if not artifacts:
                errors.append("no Maven artifacts to verify")
                v.transient.append(False)
            v.check_maven(artifacts, args.staging)
        if args.target == "generic":
            for name, files in expected_apks.items():
                v.check_apks(base, name, version, files)
        if args.target in ("nuget", "all"):
            sdk_version = args.version or read_project_version(root)
            # The two releases predating the .NET SDK remain independently verifiable.
            if args.target == "nuget" or sdk_version not in ("0.0.18", "0.0.19"):
                v.check_nuget(base, sdk_version, args.pack_dir)
        if args.target in ("npm", "all"):
            packages = workspace_packages(args.workspace or root / "clients" / "ts")
            if not packages:
                errors.append("no public npm packages to verify")
                v.transient.append(False)
            v.check_npm(packages, args.pack_dir)
        return errors, v.transient

    deadline = monotonic() + args.settle_timeout
    waits = 0
    try:
        while True:
            lines: list[str] = []
            errors, flags = attempt(lines.append)
            if not errors or not all(flags) or monotonic() >= deadline:
                break
            waits += 1
            log(f"waiting {args.poll_interval:g}s for the registry to show {len(errors)} not-yet-visible item(s) "
                f"(propagation, wait #{waits}, giving up after {args.settle_timeout:g}s in total); e.g. {errors[0]}")
            sleep(args.poll_interval)
    except RuntimeError as e:  # OIDC token endpoint failed
        print(f"verify_registry: {e}", file=sys.stderr)
        return 1
    for line in lines:
        log(line)
    if errors:
        log(f"\n{len(errors)} problem(s) found")
        return 1
    log("\nall required packages and their dependencies resolve")
    return 0


if __name__ == "__main__":
    sys.exit(main())

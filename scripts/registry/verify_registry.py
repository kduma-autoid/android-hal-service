#!/usr/bin/env python3
"""Pre-switch verification of the HAL packages in the Serverless Registry (plan 16.2, 18.5).

Read-only: only GET requests. Python 3 standard library only.

  verify_registry.py maven [--staging DIR] [--version V]
  verify_registry.py npm   [--workspace DIR] [--pack-dir DIR]
  verify_registry.py all   (maven + npm)
  verify_registry.py list  (print the required Maven group:artifact:version lines, no network)

Maven: every required `dev.duma.android.hal*` artifact version must resolve (POM + main artifact) and, when a
local staging repository is given, every uploaded file must have the same SHA-256 in the registry. The POMs are
then walked: each `dev.duma.android.hal*` dependency (all scopes except test) must resolve too, and each other
dependency must exist on Google Maven or Maven Central (direct dependencies only; `--no-external` skips that).
npm: every public workspace package must be in the packument, its tarball must download (and match the local
`pnpm pack` tarball if `--pack-dir` is given), and every `@kduma-autoid/*` dependency range must be satisfiable.

Authentication: `--token` / REGISTRY_TOKEN (format project:secret) is sent as `Authorization: Bearer`.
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
import sys
import urllib.error
import urllib.parse
import urllib.request
import xml.etree.ElementTree as ET
from pathlib import Path

HAL_GROUP_PREFIX = "dev.duma.android.hal"
NPM_SCOPE_PREFIX = "@kduma-autoid/"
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


class Http:
    """GET helper; `get` returns (status, body) and never raises on HTTP errors."""

    def __init__(self, token: str | None = None, timeout: int = 60):
        self.token = token
        self.timeout = timeout
        self._opener = urllib.request.build_opener(_StripAuthOnRedirect)

    def get(self, url: str, auth: bool = True) -> tuple[int, bytes]:
        headers = {"User-Agent": "hal-registry-verify"}
        if auth and self.token:
            headers["Authorization"] = f"Bearer {self.token}"
        req = urllib.request.Request(url, headers=headers)
        try:
            with self._opener.open(req, timeout=self.timeout) as resp:
                return resp.status, resp.read()
        except urllib.error.HTTPError as e:
            return e.code, e.read() if e.fp else b""
        except urllib.error.URLError as e:
            return 0, str(e.reason).encode()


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


def discover_repo(root: Path, version: str) -> list[tuple[str, str, str]]:
    """Without a staging dir: publishLibrary=true modules (artifactId = directory name) + vendor AARs."""
    found = []
    for props in sorted(root.rglob("gradle.properties")):
        rel = props.relative_to(root).parts
        if "node_modules" in rel or "build" in rel or ".context" in rel:
            continue
        if re.search(r"^\s*publishLibrary\s*=\s*true\s*$", props.read_text(), re.M):
            found.append(("dev.duma.android.hal", props.parent.name, version))
    vendor = root / "vendor" / "build.gradle.kts"
    if vendor.exists():
        for m in re.finditer(r'artifactId\s*=\s*"([^"]+)",\s*version\s*=\s*"([^"]+)"', vendor.read_text()):
            found.append(("dev.duma.android.hal.vendor", m.group(1), m.group(2)))
    return found


class Verifier:
    def __init__(self, http, base_maven: str, base_npm: str, auth: bool, errors: list, log=print, external=True):
        self.http, self.maven, self.npm, self.auth = http, base_maven.rstrip("/"), base_npm.rstrip("/"), auth
        self.errors, self.log, self.external = errors, log, external
        self._external_cache: dict = {}

    def fail(self, message: str) -> None:
        self.errors.append(message)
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
            self.fail(f"{label}: POM not resolvable (HTTP {status})")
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
                self.fail(f"{label}: main artifact .{pom['packaging']} missing (HTTP {status})")
        if staging is not None:
            vdir = staging / gav_path(group, artifact, version)
            for f in sorted(vdir.iterdir()):
                if f.suffix in CHECKSUM_SUFFIXES or not f.is_file():
                    continue
                status, remote = self.http.get(f"{self.maven}/{gav_path(group, artifact, version)}/{f.name}.sha256", self.auth)
                if status != 200:
                    self.fail(f"{label}: {f.name} not in registry (HTTP {status})")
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
        ok = any(self.http.get(f"{repo}/{path}", False)[0] == 200 for repo in EXTERNAL_REPOS)
        self._external_cache[key] = ok
        if not ok:
            self.fail(f"{owner}: external dependency {group}:{artifact}:{version} not found on Google Maven / Maven Central")

    # -- npm
    def check_npm(self, packages, pack_dir: Path | None) -> None:
        packuments: dict[str, dict | None] = {}

        def packument(name):
            if name not in packuments:
                status, body = self.http.get(f"{self.npm}/{name}", self.auth)
                packuments[name] = json.loads(body) if status == 200 else None
                if status != 200:
                    self.fail(f"{name}: packument not resolvable (HTTP {status})")
            return packuments[name]

        for name, version in packages:
            doc = packument(name)
            if doc is None:
                continue
            entry = doc.get("versions", {}).get(version)
            if entry is None:
                self.fail(f"{name}@{version}: version missing in the registry")
                continue
            dist = entry.get("dist", {})
            tarball_url = dist.get("tarball")
            status, data = self.http.get(tarball_url, self.auth) if tarball_url else (0, b"")
            if status != 200:
                self.fail(f"{name}@{version}: tarball not downloadable (HTTP {status})")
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
                        self.fail(f"{name}@{version}: {kind} {dep}@{rng} is not satisfiable from the registry")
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
    p.add_argument("target", choices=["maven", "npm", "all", "list"])
    p.add_argument("--registry", default=os.environ.get("REGISTRY_URL") or DEFAULT_REGISTRY)
    p.add_argument("--token", default=os.environ.get("REGISTRY_TOKEN"), help="project:secret (default $REGISTRY_TOKEN)")
    p.add_argument("--public", nargs="?", const=DEFAULT_PUBLIC, metavar="URL",
                   help="verify the public read host without credentials (default %s)" % DEFAULT_PUBLIC)
    p.add_argument("--staging", type=Path, help="local Maven staging repository (default: discover from the repo)")
    p.add_argument("--version", help="Maven version for discovery from the repo (default projectVersion)")
    p.add_argument("--workspace", type=Path, help="pnpm workspace root (default clients/ts)")
    p.add_argument("--pack-dir", type=Path, help="directory with locally packed tarballs to compare against")
    p.add_argument("--group", action="append", default=[], help="only verify this exact groupId (repeatable; no prefix match)")
    p.add_argument("--no-external", action="store_true", help="do not check non-HAL dependencies on Google/Central")
    return p


def main(argv=None, http=None, log=print) -> int:
    args = build_parser().parse_args(argv)
    root = Path(__file__).resolve().parents[2]
    errors: list[str] = []
    if args.target == "list":  # one `group:artifact:version` per line (input for verify-gradle-resolution.sh)
        found = discover_staging(args.staging) if args.staging else discover_repo(root, args.version or read_project_version(root))
        found = [a for a in found if not args.group or a[0] in args.group]
        for group, artifact, version in found:
            log(f"{group}:{artifact}:{version}")
        return 0 if found else 1
    if args.public:
        base, auth = args.public.rstrip("/"), False
    else:
        if not args.token:
            print("verify_registry: no credentials (--token / REGISTRY_TOKEN); use --public for the anonymous check", file=sys.stderr)
            return 2
        base, auth = args.registry.rstrip("/"), True
    http = http or Http(args.token if auth else None)
    v = Verifier(http, f"{base}/maven", f"{base}/npm", auth, errors, log, external=not args.no_external)
    if args.target in ("maven", "all"):
        if args.staging:
            artifacts = discover_staging(args.staging)
        else:
            artifacts = discover_repo(root, args.version or read_project_version(root))
        if args.group:
            artifacts = [a for a in artifacts if a[0] in args.group]
        if not artifacts:
            errors.append("no Maven artifacts to verify")
        v.check_maven(artifacts, args.staging)
    if args.target in ("npm", "all"):
        packages = workspace_packages(args.workspace or root / "clients" / "ts")
        if not packages:
            errors.append("no public npm packages to verify")
        v.check_npm(packages, args.pack_dir)
    if errors:
        log(f"\n{len(errors)} problem(s) found")
        return 1
    log("\nall required packages and their dependencies resolve")
    return 0


if __name__ == "__main__":
    sys.exit(main())

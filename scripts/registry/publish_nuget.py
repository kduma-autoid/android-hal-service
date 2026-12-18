#!/usr/bin/env python3
"""Validate the staged SDK, publish it only on its release tag and verify the downloaded archive."""
import argparse
import os
from pathlib import Path
import subprocess
import sys
import xml.etree.ElementTree as ET
import zipfile

sys.path.insert(0, str(Path(__file__).resolve().parent))
import verify_registry  # noqa: E402


def main(argv=None):
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--dry-run", action="store_true")
    parser.add_argument("directory", type=Path)
    args = parser.parse_args(argv)
    version = verify_registry.read_project_version(Path(__file__).resolve().parents[2])
    if not args.dry_run and os.environ.get("GITHUB_REF") != f"refs/tags/v{version}":
        parser.error("publishing NuGet requires the matching release tag")

    name = verify_registry.NUGET_ID
    package = args.directory / f"{name}.{version}.nupkg"
    if list(args.directory.glob("*.nupkg")) != [package]:
        parser.error(f"expected exactly {package}")
    try:
        with zipfile.ZipFile(package) as archive:
            nuspec = ET.fromstring(archive.read(f"{name}.nuspec"))
    except (OSError, zipfile.BadZipFile, KeyError, ET.ParseError) as error:
        parser.error(f"invalid {package}: {error}")
    if (nuspec.findtext("{*}metadata/{*}id"), nuspec.findtext("{*}metadata/{*}version")) != (name, version):
        parser.error(f"expected {name}@{version} in the package manifest")

    print(f"NuGet {name}@{version}: {package}", flush=True)
    if args.dry_run:
        return 0
    cmd = ["sreg", "nuget", "publish", "--archive", str(package), "--skip-existing", "--oidc"]
    project = os.environ.get("REGISTRY_OIDC_PROJECT")
    if project:
        cmd.extend(["--oidc-project", project])
    result = subprocess.run(cmd)
    if result.returncode:
        return result.returncode
    return verify_registry.main(["nuget", "--auth", "oidc", "--version", version, "--pack-dir", str(args.directory)])


if __name__ == "__main__":
    sys.exit(main())

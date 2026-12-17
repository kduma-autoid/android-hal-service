#!/usr/bin/env python3
"""Publish one generic package per Android application. --dry-run never contacts the registry."""
import argparse
import json
import os
from pathlib import Path
import subprocess
import sys
import tempfile

sys.path.insert(0, str(Path(__file__).resolve().parent))
import verify_registry  # noqa: E402


def main(argv=None):
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--dry-run", action="store_true")
    parser.add_argument("version")
    parser.add_argument("directory", type=Path)
    args = parser.parse_args(argv)
    if not args.dry_run and os.environ.get("GITHUB_REF") != f"refs/tags/v{args.version}":
        parser.error("publishing APKs requires the matching release tag")

    # Validate the entire batch before the first upload. A standalone repository can
    # pass just its own bundle's directory and release tag.
    try:
        packages = verify_registry.apk_packages(args.directory, args.version)
    except (OSError, ValueError, subprocess.CalledProcessError) as error:
        parser.error(str(error))
    auth = ["--oidc"]
    project = os.environ.get("REGISTRY_OIDC_PROJECT")
    if project:
        auth.extend(["--oidc-project", project])

    failed = []
    for name, files in packages.items():
        spec = [{"path": str(path), "labels": labels} for path, labels in files.items()]
        print(f"generic {name}@{args.version}: {json.dumps(spec)}", flush=True)
        if args.dry_run:
            continue
        # --label would apply the same values to every APK in this package.
        with tempfile.TemporaryDirectory() as tmp:
            manifest = Path(tmp) / "files.json"
            manifest.write_text(json.dumps(spec), encoding="utf-8")
            result = subprocess.run(["sreg", "generic", "publish", name, args.version, "--spec", manifest,
                                     "--no-append", "--skip-existing", *auth])
        if result.returncode:
            failed.append(name)
    if failed:
        print(f"Failed generic packages: {', '.join(failed)}", file=sys.stderr)
        return 1
    if args.dry_run:
        return 0
    # A skipped conflict is only successful if filenames, sizes, hashes and labels all match.
    return verify_registry.main(["generic", "--auth", "oidc", "--version", args.version,
                                 "--apk-dir", str(args.directory)])


if __name__ == "__main__":
    sys.exit(main())

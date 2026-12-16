"""Bundle only release AARs that are not part of this build's Maven publication."""

import argparse
import hashlib
from pathlib import Path
from zipfile import ZipFile


def sha256(path: Path) -> bytes:
    return hashlib.sha256(path.read_bytes()).digest()


def main() -> None:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("artifacts", type=Path)
    parser.add_argument("staging", type=Path)
    parser.add_argument("archive", type=Path)
    args = parser.parse_args()

    # Match the exact group passed to publish-maven.sh. Vendor packages have their own workflow.
    # The stable/development filenames differ between Gradle and Releases, so compare the bytes.
    group = args.staging / "dev/duma/android/hal"
    published = {
        sha256(aar)
        for pom in group.glob("*/*/*.pom")
        for aar in pom.parent.glob("*.aar")
    }
    aars = sorted(args.artifacts.glob("*.aar"))
    if not aars or not published:
        parser.error("expected AARs in both the Android artifacts and the staged Maven group")

    extras = [aar for aar in aars if sha256(aar) not in published]
    print(f"{len(aars)} AARs: {len(aars) - len(extras)} in Maven, {len(extras)} in the release archive")
    if not extras:
        args.archive.unlink(missing_ok=True)
        return
    # AARs are already compressed ZIP files. Preserve the original filenames and bytes.
    with ZipFile(args.archive, "w") as bundle:
        for aar in extras:
            bundle.write(aar, aar.name)


if __name__ == "__main__":
    main()

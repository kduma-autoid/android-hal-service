"""Normalize ZIP clocks and NuGet OPC IDs so release retries verify the same archive."""
import io
from pathlib import Path
import re
import sys
import zipfile


def normalize(data):
    result = io.BytesIO()
    with zipfile.ZipFile(io.BytesIO(data)) as archive, zipfile.ZipFile(result, "w") as output:
        for name in sorted(archive.namelist()):
            content = archive.read(name)
            if name == "_rels/.rels":
                content = re.sub(rb'/[0-9a-f]{32}\.psmdcp', b'/hal.psmdcp', content)
                # NuGet generates arbitrary unique relationship IDs.
                numbers = iter(range(1, 100))
                content = re.sub(rb'Id="R[0-9A-F]+"', lambda _: f'Id="R{next(numbers)}"'.encode(), content)
            elif name.endswith(".psmdcp"):
                name = re.sub(r'/[0-9a-f]{32}\.psmdcp', '/hal.psmdcp', name)
            elif name.endswith("/KDuma.AutoId.Hal.Client.aar"):
                # The .NET Android SDK stamps each embedded JVM library at assembly time.
                content = normalize(content)
            output.writestr(zipfile.ZipInfo(name), content, compress_type=zipfile.ZIP_DEFLATED)
    return result.getvalue()


if __name__ == "__main__":
    package = Path(sys.argv[1])
    package.write_bytes(normalize(package.read_bytes()))

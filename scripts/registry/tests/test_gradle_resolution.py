"""Exercise the verifier's Gradle environment without network access."""
import os
import subprocess
import tempfile
import unittest
from pathlib import Path

SCRIPT = Path(__file__).resolve().parents[1] / "verify-gradle-resolution.sh"


class GradleResolutionTest(unittest.TestCase):
    def test_fresh_home_for_live_registry_is_shared_by_both_calls_and_removed(self):
        with tempfile.TemporaryDirectory() as tmp:
            root = Path(tmp)
            cache = root / "runner-cache"
            cache.mkdir()
            (cache / "vendor.aar").touch()
            pom = root / "staging/dev/duma/android/hal/core/1/core-1.pom"
            pom.parent.mkdir(parents=True)
            pom.touch()
            gradle = root / "gradle"
            gradle.write_text("""#!/usr/bin/env bash
set -eu
echo "$GRADLE_USER_HOME" >> "$CALLS"
if [[ "$*" == *--version* ]]; then
    mkdir -p "$GRADLE_USER_HOME"
    touch "$GRADLE_USER_HOME/warmed"
else
    test -f "$GRADLE_USER_HOME/warmed"
    test ! -e "$GRADLE_USER_HOME/vendor.aar"
fi
""")
            gradle.chmod(0o755)
            log = root / "calls"
            env = dict(os.environ, GRADLE_CMD=str(gradle), CALLS=str(log),
                       GRADLE_USER_HOME=str(cache), REGISTRY_TOKEN="test:fake")
            subprocess.run([str(SCRIPT), "--repo-url", "https://registry.invalid/maven",
                            "--staging", str(root / "staging")], check=True, env=env, capture_output=True)
            warmup, resolve = log.read_text().splitlines()
            self.assertEqual(warmup, resolve)
            self.assertNotEqual(Path(resolve), cache)
            self.assertFalse(Path(resolve).exists())
            self.assertTrue((cache / "vendor.aar").exists())

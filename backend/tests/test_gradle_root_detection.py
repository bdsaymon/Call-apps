"""Exercise the actual Gradle-root detection embedded in the Actions workflow."""
import os
from pathlib import Path
import subprocess
import tempfile
import textwrap
import unittest

WORKFLOW = Path(__file__).resolve().parents[2] / ".github/workflows/smfta-android-build.yml"


def workflow_script():
    text = WORKFLOW.read_text()
    block = text.split("          python3 - <<'PYROOT'\n", 1)[1].split("          PYROOT\n", 1)[0]
    return textwrap.dedent(block)


class TestGradleRootDetection(unittest.TestCase):
    def setUp(self):
        self.tmp = tempfile.TemporaryDirectory()
        self.root = Path(self.tmp.name)
        self.env_file = self.root / "actions-env"
        self.addCleanup(self.tmp.cleanup)

    def project(self, name):
        root = self.root / name
        (root / "app/src/main").mkdir(parents=True)
        (root / "settings.gradle.kts").write_text('rootProject.name = "test"')
        (root / "app/src/main/AndroidManifest.xml").write_text("<manifest />")

    def detect(self, requested=""):
        env = {**os.environ, "GITHUB_ENV": str(self.env_file), "REQUESTED_PROJECT_DIR": requested}
        return subprocess.run(["python3", "-c", workflow_script()], cwd=self.root, env=env,
                              capture_output=True, text=True)

    def test_detects_nested_project(self):
        self.project("nested/android")
        result = self.detect()
        self.assertEqual(result.returncode, 0, result.stderr)
        self.assertEqual(self.env_file.read_text(), "GRADLE_ROOT=nested/android\n")

    def test_ambiguous_projects_require_explicit_root(self):
        self.project("first")
        self.project("second")
        self.assertNotEqual(self.detect().returncode, 0)
        self.assertEqual(self.detect("second").returncode, 0)
        self.assertEqual(self.env_file.read_text(), "GRADLE_ROOT=second\n")

    def test_rejects_root_outside_repository(self):
        self.assertNotEqual(self.detect("..").returncode, 0)

    def test_rejects_non_android_gradle_project(self):
        (self.root / "settings.gradle").write_text("")
        self.assertNotEqual(self.detect().returncode, 0)

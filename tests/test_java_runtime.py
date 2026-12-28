import shutil
import subprocess
import tempfile
import unittest
from pathlib import Path

REPO_ROOT = Path(__file__).resolve().parent.parent
TEST_JAVA_DIR = REPO_ROOT / "tests" / "java"
STUDIO_SRC_DIR = REPO_ROOT / "dex" / "studio_src" / "com" / "custom" / "gboard"

STUDIO_PURE_JAVA_FILES = [
    "StudioHostedKeyboard.java",
    "StudioLayoutModel.java",
    "StudioTextUtils.java",
    "StudioJsonCodec.java",
    "StudioValidator.java",
    "StudioRuleEngine.java",
    "StudioHistoryStack.java",
    "StudioBackupManager.java",
]


class JavaRuntimeTests(unittest.TestCase):
    def test_studio_java_unit_tests(self):
        javac = shutil.which("javac")
        java = shutil.which("java")
        self.assertIsNotNone(javac, "javac is required to run Studio JVM unit tests")
        self.assertIsNotNone(java, "java is required to run Studio JVM unit tests")

        studio_sources = [STUDIO_SRC_DIR / name for name in STUDIO_PURE_JAVA_FILES]
        missing = [str(p.relative_to(REPO_ROOT)) for p in studio_sources if not p.is_file()]
        self.assertEqual(missing, [], f"Missing studio_src Java files: {missing}")

        shim_sources = sorted(TEST_JAVA_DIR.rglob("*.java"))
        self.assertTrue(shim_sources, f"No Java test/shim files found under {TEST_JAVA_DIR}")

        all_sources = [str(p) for p in shim_sources + studio_sources]

        with tempfile.TemporaryDirectory(prefix="glt_studio_tests_") as tmpdir:
            out_dir = Path(tmpdir) / "classes"
            out_dir.mkdir(parents=True, exist_ok=True)

            compile_cmd = [
                javac,
                "-encoding", "UTF-8",
                "-d", str(out_dir),
                *all_sources,
            ]
            comp = subprocess.run(compile_cmd, capture_output=True, text=True)
            self.assertEqual(
                comp.returncode,
                0,
                f"javac failed (exit {comp.returncode}):\nSTDOUT:\n{comp.stdout}\nSTDERR:\n{comp.stderr}",
            )

            run_cmd = [
                java,
                "-Dfile.encoding=UTF-8",
                "-cp", str(out_dir),
                "StudioUnitTests",
            ]
            run = subprocess.run(run_cmd, capture_output=True, text=True)
            self.assertEqual(
                run.returncode,
                0,
                f"StudioUnitTests failed (exit {run.returncode}):\nSTDOUT:\n{run.stdout}\nSTDERR:\n{run.stderr}",
            )

            pass_lines = [line for line in run.stdout.splitlines() if line.startswith("PASS ")]
            fail_lines = [line for line in run.stdout.splitlines() if line.startswith("FAIL ")]
            self.assertEqual(fail_lines, [], f"Unexpected FAIL lines:\n{run.stdout}")
            self.assertGreaterEqual(len(pass_lines), 15, f"Too few passed tests:\n{run.stdout}")


if __name__ == "__main__":
    unittest.main()

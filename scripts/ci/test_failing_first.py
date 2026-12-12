from __future__ import annotations

import json
import os
import subprocess
import sys
import tempfile
import textwrap
import unittest
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent))

import failing_first as ff

FAKE_PYTEST = textwrap.dedent("""
    import sys
    from pathlib import Path

    report = next(arg.split("=", 1)[1] for arg in sys.argv if arg.startswith("--junitxml="))
    state_file = Path("state.txt")
    state = state_file.read_text(encoding="utf-8").strip() if state_file.is_file() else "fail"
    shapes = {
        "pass": (0, 1, 0, 0, 0),
        "fail": (1, 1, 1, 0, 0),
        "error": (2, 1, 0, 1, 0),
        "skip": (0, 1, 0, 0, 1),
    }
    if state == "noreport":
        sys.exit(1)
    rc, tests, failures, errors, skipped = shapes[state]
    Path(report).write_text(
        f'<testsuites><testsuite name="pytest" tests="{tests}" failures="{failures}" '
        f'errors="{errors}" skipped="{skipped}"/></testsuites>',
        encoding="utf-8",
    )
    sys.exit(rc)
""")

def _git(repo: Path, *args: str) -> str:
    env = {**os.environ, "GIT_AUTHOR_NAME": "t", "GIT_AUTHOR_EMAIL": "t@example.invalid",
           "GIT_COMMITTER_NAME": "t", "GIT_COMMITTER_EMAIL": "t@example.invalid"}
    result = subprocess.run(["git", *args], cwd=repo, capture_output=True, text=True, env=env, check=True)
    return result.stdout.strip()


class Repo:
    def __init__(self, root: Path):
        self.root = root
        self.backend = root / "backend"
        (self.backend / "tests").mkdir(parents=True)
        _git(root, "init", "-q")

    def write(self, files: dict[str, str | None]) -> None:
        for name, body in files.items():
            path = self.root / name
            if body is None:
                if path.exists():
                    path.unlink()
                continue
            path.parent.mkdir(parents=True, exist_ok=True)
            path.write_text(body, encoding="utf-8")

    def commit(self, files: dict[str, str | None], message: str) -> str:
        self.write(files)
        _git(self.root, "add", "-A")
        _git(self.root, "commit", "-q", "--allow-empty", "-m", message)
        return _git(self.root, "rev-parse", "HEAD")

    def manifest(self, entries: list[dict]) -> Path:
        path = self.root / "manifest.json"
        path.write_text(json.dumps(entries), encoding="utf-8")
        return path

    def clean(self) -> bool:
        return _git(self.root, "status", "--porcelain", "--", "backend") == ""


class FakePytestRuns(unittest.TestCase):
    def setUp(self):
        self._dir = tempfile.TemporaryDirectory()
        base = Path(self._dir.name)
        self.repo = Repo(base / "repo")
        fake = base / "fake_pytest.py"
        fake.write_text(FAKE_PYTEST, encoding="utf-8")
        self.cmd = [sys.executable, str(fake)]
        self.repo.commit({"backend/tests/test_thing.py": "", "backend/keep.txt": "x"}, "base")

    def tearDown(self):
        self._dir.cleanup()

    def _run(self, entries: list[dict]) -> int:
        manifest = self.repo.manifest(entries)
        return ff.run(manifest, self.repo.root, self.repo.backend, self.cmd)

    def _entry(self, to: str, revert: list[str] | None = None, name: str = "a-proof") -> dict:
        return {"id": name, "tests": ["tests/test_thing.py::test_it"],
                "revert": revert or ["backend/state.txt"], "to": to}

    def test_a_fix_that_fails_reverted_and_passes_at_head_is_proven(self):
        before = self.repo.commit({"backend/state.txt": "fail"}, "broken")
        self.repo.commit({"backend/state.txt": "pass"}, "fixed")
        self.assertEqual(self._run([self._entry(before)]), 0)
        self.assertTrue(self.repo.clean())
        self.assertEqual((self.repo.backend / "state.txt").read_text(encoding="utf-8"), "pass")

    def test_tests_that_pass_with_the_fix_reverted_prove_nothing(self):
        before = self.repo.commit({"backend/state.txt": "pass\n"}, "already fine")
        self.repo.commit({"backend/state.txt": "pass"}, "fixed")
        self.assertEqual(self._run([self._entry(before)]), 1)
        self.assertTrue(self.repo.clean())

    def test_tests_that_fail_at_head_fail_the_run(self):
        before = self.repo.commit({"backend/state.txt": "fail"}, "broken")
        self.repo.commit({"backend/state.txt": "fail\n"}, "still broken")
        self.assertEqual(self._run([self._entry(before)]), 1)
        self.assertTrue(self.repo.clean())

if __name__ == "__main__":
    unittest.main()

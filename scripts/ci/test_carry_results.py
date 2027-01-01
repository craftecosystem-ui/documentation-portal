from __future__ import annotations

import json
import os
import re
import subprocess
import sys
import tempfile
import unittest
from datetime import datetime, timezone
from pathlib import Path
from unittest import mock

sys.path.insert(0, str(Path(__file__).resolve().parent))

import carry_results as cr

REPO = Path(__file__).resolve().parents[2]
WORKFLOWS = REPO / ".github" / "workflows"
NOW = datetime(2027, 1, 1, 12, 0, tzinfo=timezone.utc).timestamp()
ME = "o/r"
FLOW = "design-fidelity.yml"
START = {
    f".github/workflows/{FLOW}": "one",
    ".github/actions/setup/action.yml": "one",
    "scripts/ci/carry_results.py": "one",
    "scripts/ci/interview_stack.sh": "one",
    "android/app/Main.kt": "one",
    "android/app/src/main/res/raw/india.bin": "one",
    "backend/app/main.py": "one",
    "frontend/app/page.tsx": "one",
    "frontend/public/boundaries/india.json": "one",
    "docs/CI.md": "one",
    "docs/design-fidelity/boards/canvas.json": "one",
    "shared/web-common.sha256": "one",
    "shared/transcript-contract.json": "one",
}
ALL = {name for job in cr.JOBS[FLOW].values() for name in job["names"]}


class Carrying(unittest.TestCase):
    def setUp(self) -> None:
        held = tempfile.TemporaryDirectory()
        self.addCleanup(held.cleanup)
        self.root = Path(held.name)
        self.git("init", "-q", "-b", "main")
        for key, value in (("user.name", "ci"), ("user.email", "ci@example.invalid"), ("core.autocrlf", "false"), ("commit.gpgsign", "false")):
            self.git("config", key, value)
        self.base = self.commit(**START)
        self.git("checkout", "-q", "-b", "batch")
        self.first = self.commit(**{"backend/app/main.py": "two"})
        self.runs: list[dict] = []
        self.jobs: dict[int, list[dict]] = {}

    def git(self, *args: str) -> str:
        return subprocess.run(["git", "-C", str(self.root), *args], check=True, capture_output=True, text=True).stdout.strip()

    def commit(self, **files: str) -> str:
        for name, text in files.items():
            path = self.root / name
            path.parent.mkdir(parents=True, exist_ok=True)
            path.write_text(text, encoding="utf-8")
        self.git("add", "-A")
        self.git("commit", "-q", "--allow-empty", "-m", "change")
        return self.git("rev-parse", "HEAD")

    def ran(self, sha: str, hour: int = 10, marker: str = "success", **other: object) -> int:
        number = len(self.runs) + 1
        results = {name: "success" for name in ALL} | dict(other.pop("results", {}))
        run = {
            "id": number,
            "event": "pull_request",
            "path": f".github/workflows/{FLOW}",
            "head_branch": "batch",
            "head_sha": sha,
            "created_at": f"2027-01-01T{hour:02d}:00:00Z",
            "repository": {"full_name": ME},
            "head_repository": {"full_name": ME},
            "pull_requests": [{"number": 7}],
        }
        self.runs.append(run | other)
        jobs = [{"name": name, "status": "completed", "conclusion": result} for name, result in results.items() if result]
        jobs.append({"name": cr.MARKER_JOB, "status": "completed", "conclusion": "success", "steps": [{"name": cr.MARKER_STEP, "conclusion": marker}]})
        self.jobs[number] = jobs
        return number

    def api(self, path: str) -> dict:
        if "/workflows/" in path:
            return {"workflow_runs": self.runs}
        jobs = self.jobs[int(re.search(r"/runs/(\d+)/jobs", path)[1])]
        return {"total_count": len(jobs), "jobs": jobs}

    def choose(self, head: str, base: str | None = None) -> dict[str, dict]:
        carried, runs_again = cr.choose(
            self.api, cr.Git(self.root), repo=ME, workflow=FLOW, branch="batch", pull=7, run_id=99, base=base or self.base, head=head, now=NOW
        )
        self.assertEqual(set(cr.JOBS[FLOW]), set(carried) | set(runs_again))
        self.assertFalse(set(carried) & set(runs_again))
        return carried

    def test_a_mend_of_prose_and_hash_lists_carries_everything(self) -> None:
        self.ran(self.first)
        head = self.commit(**{"docs/CI.md": "two", "shared/web-common.sha256": "two"})
        self.assertEqual({key: {"run": 1, "sha": self.first} for key in cr.JOBS[FLOW]}, self.choose(head))

    def test_each_surface_runs_only_what_reads_it(self) -> None:
        self.ran(self.first)
        for path, runs_again in (
            ("frontend/app/page.tsx", {"web", "interview-web", "pairs"}),
            ("android/app/Main.kt", {"android", "interview-android", "pairs"}),
            ("backend/app/main.py", {"interview-web", "interview-android", "pairs"}),
            ("frontend/public/boundaries/india.json", set(cr.JOBS[FLOW])),
            ("docs/design-fidelity/boards/canvas.json", set(cr.JOBS[FLOW])),
            ("shared/transcript-contract.json", set(cr.JOBS[FLOW])),
            ("scripts/ci/interview_stack.sh", set(cr.JOBS[FLOW])),
            ("somewhere/new.txt", set(cr.JOBS[FLOW])),
        ):
            with self.subTest(path):
                self.git("checkout", "-q", "-B", "batch", self.first)
                self.assertEqual(set(cr.JOBS[FLOW]) - runs_again, set(self.choose(self.commit(**{path: "three"}))))

    def test_a_file_that_was_moved_or_deleted_counts_at_its_old_place(self) -> None:
        self.ran(self.first)
        self.git("mv", "android/app/Main.kt", "docs/Main.kt")
        self.assertNotIn("android", self.choose(self.commit()))

    def test_every_push_since_the_green_one_counts_not_only_the_last(self) -> None:
        self.ran(self.first)
        second = self.commit(**{"android/app/Main.kt": "two"})
        self.ran(second, 11, results={name: "cancelled" for name in ALL})
        self.assertEqual({"web", "interview-web"}, set(self.choose(self.commit(**{"docs/CI.md": "two"}))))

    def test_a_skipped_job_is_passed_over_for_the_run_that_did_the_work(self) -> None:
        self.ran(self.first)
        second = self.commit(**{"docs/CI.md": "two"})
        self.ran(second, 11, results={name: "skipped" for name in ALL})
        carried = self.choose(self.commit(**{"docs/CI.md": "three"}))
        self.assertEqual({1}, {proof["run"] for proof in carried.values()})

    def test_a_job_green_in_a_cancelled_run_counts_and_its_cancelled_neighbour_does_not(self) -> None:
        self.ran(self.first, results={cr.SCREENS: "cancelled"}, conclusion="cancelled")
        self.assertEqual({"web", "interview-web", "interview-android"}, set(self.choose(self.commit(**{"docs/CI.md": "two"}))))

    def test_a_failure_on_a_newer_push_is_never_covered_by_an_older_green(self) -> None:
        for result in ("failure", "timed_out", "action_required", "neutral"):
            with self.subTest(result):
                self.runs, self.jobs = [], {}
                self.git("checkout", "-q", "-B", "batch", self.first)
                self.ran(self.first)
                second = self.commit(**{"docs/CI.md": "two"})
                self.ran(second, 11, results={cr.BOARDS: result})
                carried = self.choose(self.commit(**{"docs/CI.md": "three"}))
                self.assertNotIn("web", carried)
                self.assertIn("android", carried)

    def test_a_matrix_job_needs_every_one_of_its_parts_green_in_one_run(self) -> None:
        phone, tablet = cr.INTERVIEW_ANDROID
        for results in ({phone: "cancelled"}, {tablet: None}, {phone: "failure"}):
            with self.subTest(results):
                self.runs, self.jobs = [], {}
                self.git("checkout", "-q", "-B", "batch", self.first)
                self.ran(self.first, results=results)
                self.assertNotIn("interview-android", self.choose(self.commit(**{"docs/CI.md": "two"})))

    def test_evidence_from_elsewhere_does_not_count(self) -> None:
        head = self.commit(**{"docs/CI.md": "two"})
        for other in (
            {"head_repository": {"full_name": "fork/r"}},
            {"head_repository": None},
            {"event": "workflow_dispatch"},
            {"path": ".github/workflows/lookalike.yml"},
            {"head_branch": "another"},
            {"pull_requests": []},
            {"pull_requests": [{"number": 8}]},
            {"created_at": "2026-12-31T11:00:00Z"},
            {"created_at": "2027-01-01T13:00:00Z"},
            {"id": 99},
            {"head_sha": head},
            {"marker": "skipped"},
        ):
            with self.subTest(other):
                self.runs, self.jobs = [], {}
                self.ran(self.first, **other)
                self.assertEqual({}, self.choose(head))

    def test_a_rewritten_branch_carries_nothing(self) -> None:
        self.ran(self.first)
        self.git("checkout", "-q", "-B", "batch", self.base)
        self.assertEqual({}, self.choose(self.commit(**{"backend/app/main.py": "two", "docs/CI.md": "two"})))

    def test_when_main_moved_on_nothing_carries_until_a_run_has_tested_the_new_main(self) -> None:
        self.ran(self.first)
        self.git("checkout", "-q", "main")
        moved = self.commit(**{"docs/CI.md": "main"})
        self.git("checkout", "-q", "batch")
        with self.assertRaises(cr.Unsure):
            self.choose(self.commit(**{"docs/Other.md": "two"}), moved)
        self.git("merge", "-q", "--no-edit", "main")
        merged = self.git("rev-parse", "HEAD")
        self.assertEqual({}, self.choose(merged, moved))
        self.ran(merged, 11)
        self.assertEqual(set(cr.JOBS[FLOW]), set(self.choose(self.commit(**{"docs/Other.md": "three"}), moved)))

    def test_a_pull_request_that_changes_the_workflow_an_action_or_this_script_carries_nothing(self) -> None:
        for path in (f".github/workflows/{FLOW}", ".github/actions/setup/action.yml", "scripts/ci/carry_results.py"):
            with self.subTest(path):
                self.runs, self.jobs = [], {}
                self.git("checkout", "-q", "-B", "batch", self.first)
                altered = self.commit(**{path: "two"})
                self.ran(altered)
                with self.assertRaises(cr.Unsure):
                    self.choose(self.commit(**{"docs/CI.md": "two"}))

    def environment(self, head: str, **other: str) -> dict[str, str]:
        return {
            "CARRY_WORKFLOW": FLOW, "REPO": ME, "ACTION": "synchronize", "RUN_ATTEMPT": "1", "RUN_ID": "99", "PULL": "7", "BASE_REF": "main",
            "HEAD_REF": "batch", "HEAD_REPO": ME, "HEAD_SHA": head, "GITHUB_OUTPUT": str(self.root / ".git" / "output"), "GITHUB_STEP_SUMMARY": "",
        } | other

    def said(self, api: object = None, **other: str) -> dict:
        head = self.git("rev-parse", "batch")
        output = self.root / ".git" / "output"
        output.unlink(missing_ok=True)
        with mock.patch.dict(os.environ, self.environment(head, **other)), mock.patch.object(cr, "gh", api or self.api), \
             mock.patch.object(cr.Path, "cwd", return_value=self.root), mock.patch.object(cr.time, "time", return_value=NOW), mock.patch("builtins.print"):
            self.assertEqual(0, cr.main(["choose"]))
        line = output.read_text(encoding="utf-8")
        self.assertTrue(line.startswith("carried={"))
        return json.loads(line.removeprefix("carried="))

    def merge_of_the_push(self) -> None:
        self.git("checkout", "-q", "main")
        self.git("merge", "-q", "--no-ff", "--no-edit", "batch")

    def test_the_step_writes_what_it_carries_and_any_doubt_runs_every_job(self) -> None:
        self.ran(self.first)
        self.commit(**{"docs/CI.md": "two"})
        self.assertEqual({}, self.said(), "the checkout is not a merge")
        self.merge_of_the_push()
        self.assertEqual(set(cr.JOBS[FLOW]), set(self.said()))
        for other in ({"ACTION": "labeled"}, {"ACTION": "opened"}, {"RUN_ATTEMPT": "2"}, {"HEAD_REPO": "fork/r"}, {"BASE_REF": "other"}, {"HEAD_SHA": self.first}, {"PULL": ""}):
            with self.subTest(other):
                self.assertEqual({}, self.said(**other))

        def silent(path: str) -> dict:
            raise cr.Unsure("the API did not answer")

        self.assertEqual({}, self.said(silent))
        self.assertEqual({}, self.said(lambda path: {"message": "Not Found"}))
        self.assertEqual({}, self.said(lambda path: self.api(path) | {"total_count": 101}))

    def test_a_merge_with_a_main_that_moved_on_runs_every_job(self) -> None:
        self.ran(self.first)
        self.commit(**{"docs/CI.md": "two"})
        self.git("checkout", "-q", "main")
        self.commit(**{"docs/Other.md": "main"})
        self.merge_of_the_push()
        self.assertEqual({}, self.said())


class TheGate(unittest.TestCase):
    def needs(self, carried: object = None, changes: str = "success", **results: str) -> dict:
        jobs = {key: {"result": "success", "outputs": {}} for key in cr.JOBS[FLOW]} | {key.replace("_", "-"): {"result": result, "outputs": {}} for key, result in results.items()}
        outputs = {} if carried is None else {"carried": carried if isinstance(carried, str) else json.dumps(carried)}
        return {"changes": {"result": changes, "outputs": outputs}} | jobs

    PROOF = {"run": 5, "sha": "a" * 40}

    def test_a_skip_passes_only_with_the_result_it_was_carried_from(self) -> None:
        self.assertEqual([], cr.refused(self.needs(), "full", FLOW))
        self.assertEqual([], cr.refused(self.needs({"web": self.PROOF}, web="skipped"), "full", FLOW))
        self.assertEqual(["web is skipped"], cr.refused(self.needs(web="skipped"), "full", FLOW))
        self.assertEqual(["android is skipped"], cr.refused(self.needs({"web": self.PROOF}, web="skipped", android="skipped"), "full", FLOW))

    def test_a_failed_or_cancelled_job_never_passes(self) -> None:
        for result in ("failure", "cancelled", "", "neutral"):
            for tier in ("fast", "full"):
                with self.subTest(result=result, tier=tier):
                    self.assertEqual([f"web is {result}"], cr.refused(self.needs({"web": self.PROOF}, web=result), tier, FLOW))

    def test_an_unreadable_claim_is_no_claim(self) -> None:
        for claim in ("", "{", "[]", "null", {"web": True}, {"web": {}}, {"web": {"run": 0, "sha": "a" * 40}}, {"web": {"run": True, "sha": "a" * 40}}, {"web": {"run": "5", "sha": "a" * 40}}, {"web": {"run": 5, "sha": "abc"}}):
            with self.subTest(claim):
                self.assertEqual(["web is skipped"], cr.refused(self.needs(claim, web="skipped"), "full", FLOW))

    def test_when_the_deciding_job_did_not_succeed_nothing_is_carried(self) -> None:
        for result in ("failure", "cancelled", "skipped"):
            with self.subTest(result):
                self.assertIn("web is skipped", cr.refused(self.needs({"web": self.PROOF}, changes=result, web="skipped"), "full", FLOW))

    def test_a_job_outside_the_table_is_never_carried(self) -> None:
        needs = {"changes": {"result": "success", "outputs": {"carried": json.dumps({"build": self.PROOF})}}, "build": {"result": "skipped"}}
        self.assertEqual(["build is skipped"], cr.refused(needs, "full", "android-build.yml"))
        self.assertEqual([], cr.refused(needs, "fast", "android-build.yml"))

    def test_the_command_exits_by_the_verdict(self) -> None:
        for needs, tier, code in ((self.needs(), "", 0), (self.needs(web="skipped"), "", 1), (self.needs(web="skipped"), "fast", 0), ({}, "full", 1)):
            with mock.patch.dict(os.environ, {"NEEDS": json.dumps(needs), "TIER": tier, "CARRY_WORKFLOW": FLOW, "GITHUB_STEP_SUMMARY": ""}), mock.patch("builtins.print"):
                self.assertEqual(code, cr.main(["gate"]))


class TheWorkflows(unittest.TestCase):
    def jobs(self, workflow: str) -> dict[str, str]:
        text = (WORKFLOWS / workflow).read_text(encoding="utf-8")
        body = text[text.index("\njobs:\n") + len("\njobs:\n"):]
        parts = re.split(r"(?m)^  ([a-z][a-z-]*):\n", body)
        return dict(zip(parts[1::2], parts[2::2], strict=True))

    def test_every_carried_job_is_wired_and_named_as_the_table_says(self) -> None:
        for workflow, table in cr.JOBS.items():
            jobs = self.jobs(workflow)
            names = {name for text in jobs.values() for name in self.expanded(text)}
            self.assertIn(f"    name: {cr.MARKER_JOB}\n", jobs["changes"])
            self.assertIn(f"      - name: {cr.MARKER_STEP}\n        id: carry\n", jobs["changes"])
            self.assertIn(f"          CARRY_WORKFLOW: {workflow}\n", jobs["changes"])
            self.assertIn("      actions: read\n", jobs["changes"])
            for key, job in table.items():
                with self.subTest(workflow=workflow, job=key):
                    condition = re.search(r"(?m)^    if: (.*)$", jobs[key])[1]
                    self.assertIn(f"&& !fromJSON(needs.changes.outputs.carried || '{{}}')['{key}'].run ", condition)
                    self.assertLessEqual(set(job["names"]), names)
                    self.assertLessEqual(self.expanded(jobs[key]), set(job["names"]))

    def expanded(self, text: str) -> set[str]:
        name = re.search(r"(?m)^    name: (.*)$", text)
        if not name:
            return set()
        matrix = re.search(r"\$\{\{ matrix\.([a-z]+) \}\}", name[1])
        if not matrix:
            return {name[1]}
        values = re.search(rf"(?m)^        {matrix[1]}: \[(.*)\]$", text)[1].split(", ")
        return {name[1].replace(matrix[0], value) for value in values}

    def test_a_job_that_reads_the_other_portal_is_never_carried(self) -> None:
        for workflow, table in cr.JOBS.items():
            jobs = self.jobs(workflow)
            for key in table:
                self.assertNotRegex(jobs[key], r"peer_checkout|PEER", f"{workflow} {key}")

    def test_no_job_a_deploy_waits_for_can_be_carried(self) -> None:
        self.assertNotIn("checks.yml", cr.JOBS)
        self.assertNotIn("carried", (WORKFLOWS / "checks.yml").read_text(encoding="utf-8").replace("test_carry_results.py", ""))

    def test_what_the_table_calls_unread_is_not_named_by_the_code_those_jobs_run(self) -> None:
        for path in (REPO / "android").rglob("*.gradle.kts"):
            for line in path.read_text(encoding="utf-8").splitlines():
                if re.search(r"parentFile|\.\./", line):
                    self.assertIn('resolve("trace-engine")', line, str(path))
        climbs = re.compile(r"""["'/](?:\.\./)*(android|backend|docs|shared|trace-engine|infra)["'/]""")
        allowed = {("docs", "design-fidelity")}
        for path in (REPO / "frontend" / "e2e").glob("fidelity-*.ts"):
            for line in path.read_text(encoding="utf-8").splitlines():
                if re.search(r"\b(join|resolve|readFileSync)\(", line) and (found := climbs.search(line)):
                    self.assertTrue(any(found[1] == area and below in line for area, below in allowed), f"{path.name}: {line.strip()}")
        for path in (REPO / "backend" / "app").rglob("*.py"):
            for found in re.finditer(r"""/ "(android|frontend|docs|shared)"(?: / "([^"]+)")?(?: / "([^"]+)")?""", path.read_text(encoding="utf-8")):
                self.assertIn(found.groups(), {("frontend", "public", "boundaries"), ("android", "app", "src")}, str(path))


if __name__ == "__main__":
    unittest.main()

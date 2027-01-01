from __future__ import annotations

import json
import os
import re
import subprocess
import sys
import time
from collections.abc import Callable
from datetime import datetime, timezone
from pathlib import Path
from urllib.parse import quote

MARKER_JOB = "Changed areas"
MARKER_STEP = "Which green results of an earlier push still hold"
MAX_AGE_HOURS = 24
MAX_RUNS = 50
SELF = "scripts/ci/carry_results.py"

PROSE = (r"\.claude/", r"docs/(?!design-fidelity/)", r"README\.md$", r"shared/[A-Za-z0-9._-]+\.sha256$")
ANDROID = r"android/(?!app/src/main/res/raw/)"
BACKEND = r"backend/"
FRONTEND = r"frontend/(?!public/boundaries/)"

INTERVIEW_ANDROID = ("Take-interview screens on an Android phone", "Take-interview screens on an Android tablet")
BOARDS = "Boards and the web build at board size"
SCREENS = "Android screens at board size"
INTERVIEW_WEB = "Take-interview screens on the web at 360, 768 and 1280"

JOBS: dict[str, dict[str, dict[str, tuple[str, ...]]]] = {
    "design-fidelity.yml": {
        "web": {"names": (BOARDS,), "unread": (*PROSE, ANDROID, BACKEND)},
        "android": {"names": (SCREENS,), "unread": (*PROSE, BACKEND, FRONTEND)},
        "interview-web": {"names": (INTERVIEW_WEB,), "unread": (*PROSE, ANDROID)},
        "interview-android": {"names": INTERVIEW_ANDROID, "unread": (*PROSE, FRONTEND)},
        "pairs": {"names": ("Board and build side by side", BOARDS, SCREENS, INTERVIEW_WEB, *INTERVIEW_ANDROID), "unread": PROSE},
    },
    "android-build.yml": {
        "lint": {"names": ("Android Lint",), "unread": (*PROSE, BACKEND, FRONTEND)},
    },
    "perf-bench.yml": {
        "bench": {"names": ("Hot endpoints, before and after, on production-scale rows",), "unread": (*PROSE, ANDROID, FRONTEND)},
    },
    "trace-runtime-apk-size.yml": {
        "build": {"names": ("Release APK at the base", "Release APK at the head", "Release APK before and after"), "unread": (*PROSE, BACKEND, FRONTEND)},
    },
}

SHA = re.compile(r"[0-9a-f]{40}")


class Unsure(Exception):
    pass


def say(line: str) -> None:
    print(line)
    path = os.environ.get("GITHUB_STEP_SUMMARY")
    if path:
        with open(path, "a", encoding="utf-8") as out:
            out.write(line + "\n\n")


def gh(path: str) -> dict:
    done = subprocess.run(["gh", "api", path], capture_output=True, text=True, encoding="utf-8", timeout=60, check=False)
    if done.returncode != 0:
        raise Unsure(f"the API did not answer {path.split('?')[0]}")
    try:
        answer = json.loads(done.stdout)
    except ValueError as error:
        raise Unsure(f"the API's answer to {path.split('?')[0]} could not be read") from error
    if not isinstance(answer, dict):
        raise Unsure(f"the API's answer to {path.split('?')[0]} has another shape")
    return answer


class Git:
    def __init__(self, root: Path) -> None:
        self.root = root

    def run(self, *args: str) -> subprocess.CompletedProcess:
        return subprocess.run(["git", "-C", str(self.root), *args], capture_output=True, text=True, encoding="utf-8", timeout=120, check=False)

    def parents(self, commit: str) -> list[str]:
        done = self.run("rev-list", "--parents", "-n", "1", commit)
        if done.returncode != 0:
            raise Unsure(f"{commit} is not in this checkout")
        return done.stdout.split()[1:]

    def tree(self, commit: str) -> str:
        done = self.run("rev-parse", "--verify", f"{commit}^{{tree}}")
        if done.returncode != 0:
            raise Unsure(f"{commit} is not in this checkout")
        return done.stdout.strip()

    def is_ancestor(self, older: str, newer: str) -> bool:
        return self.run("merge-base", "--is-ancestor", older, newer).returncode == 0

    def changed(self, older: str, newer: str) -> list[str]:
        done = self.run("diff", "--no-renames", "--name-only", "-z", older, newer)
        if done.returncode != 0:
            raise Unsure(f"{older[:9]} and {newer[:9]} could not be compared")
        return [name for name in done.stdout.split("\0") if name]


def inputs_among(paths: list[str], unread: tuple[str, ...]) -> list[str]:
    return [path for path in paths if not any(re.match(pattern, path) for pattern in unread)]


def own_files_among(paths: list[str], workflow: str) -> list[str]:
    return [path for path in paths if path in (f".github/workflows/{workflow}", SELF) or path.startswith(".github/actions/")]


def age_hours(stamp: str, now: float) -> float:
    return (now - datetime.fromisoformat(stamp.replace("Z", "+00:00")).replace(tzinfo=timezone.utc).timestamp()) / 3600


def earlier_runs(api: Callable[[str], dict], repo: str, workflow: str, branch: str, pull: int, run_id: int, now: float) -> list[dict]:
    answer = api(f"repos/{repo}/actions/workflows/{workflow}/runs?event=pull_request&branch={quote(branch, safe='')}&per_page={MAX_RUNS}")
    runs = [
        run
        for run in answer["workflow_runs"]
        if run["id"] != run_id
        and run["event"] == "pull_request"
        and run["path"] == f".github/workflows/{workflow}"
        and run["head_branch"] == branch
        and run["repository"]["full_name"] == repo
        and (run["head_repository"] or {}).get("full_name") == repo
        and any(item["number"] == pull for item in run["pull_requests"])
        and SHA.fullmatch(run["head_sha"])
        and 0 <= age_hours(run["created_at"], now) <= MAX_AGE_HOURS
    ]
    return sorted(runs, key=lambda run: (run["created_at"], run["id"]), reverse=True)


def jobs_of(api: Callable[[str], dict], repo: str, run_id: int) -> list[dict]:
    answer = api(f"repos/{repo}/actions/runs/{run_id}/jobs?per_page=100")
    if answer["total_count"] != len(answer["jobs"]):
        raise Unsure(f"run {run_id} has more jobs than one page shows")
    return answer["jobs"]


def was_full_run_into_main(jobs: list[dict]) -> bool:
    markers = [job for job in jobs if job["name"] == MARKER_JOB and job["conclusion"] == "success"]
    return len(markers) == 1 and any(step["name"] == MARKER_STEP and step["conclusion"] == "success" for step in markers[0].get("steps") or [])


def verdict_of(jobs: list[dict], names: tuple[str, ...]) -> str:
    found = [job for job in jobs if job["name"] in names]
    if any(job["status"] == "completed" and job["conclusion"] not in ("success", "cancelled", "skipped") for job in found):
        return "failed"
    if sorted(job["name"] for job in found) == sorted(names) and all(job["status"] == "completed" and job["conclusion"] == "success" for job in found):
        return "green"
    return "open"


def choose(
    api: Callable[[str], dict], git: Git, *, repo: str, workflow: str, branch: str, pull: int, run_id: int, base: str, head: str, now: float
) -> tuple[dict[str, dict], dict[str, str]]:
    table = JOBS[workflow]
    if not git.is_ancestor(base, head):
        raise Unsure("main has commits this branch does not hold")
    altered = own_files_among(git.changed(base, head), workflow)
    if altered:
        raise Unsure(f"this pull request itself changes {altered[0]}")
    carried: dict[str, dict] = {}
    runs_again: dict[str, str] = {}
    for run in earlier_runs(api, repo, workflow, branch, pull, run_id, now):
        pending = [key for key in table if key not in carried and key not in runs_again]
        if not pending:
            break
        sha = run["head_sha"]
        if sha == head or not git.is_ancestor(base, sha) or not git.is_ancestor(sha, head):
            continue
        jobs = jobs_of(api, repo, run["id"])
        full = was_full_run_into_main(jobs)
        changed: list[str] | None = None
        for key in pending:
            verdict = verdict_of(jobs, table[key]["names"])
            if verdict == "failed":
                runs_again[key] = f"it failed on {sha[:9]}"
            if verdict != "green" or not full:
                continue
            if changed is None:
                changed = git.changed(sha, head)
            touched = inputs_among(changed, table[key]["unread"])
            if touched:
                runs_again[key] = f"{touched[0]}{f' and {len(touched) - 1} more' if len(touched) > 1 else ''} changed since it was green on {sha[:9]}"
            else:
                carried[key] = {"run": run["id"], "sha": sha}
    for key in table:
        if key not in carried:
            runs_again.setdefault(key, "no earlier push of the last day has it green")
    return carried, runs_again


def choose_from_environment(root: Path) -> dict[str, dict]:
    env = os.environ
    workflow = env["CARRY_WORKFLOW"]
    repo = env["REPO"]
    if env["ACTION"] != "synchronize":
        raise Unsure(f"only a new push carries results, and this is '{env['ACTION']}'")
    if env["RUN_ATTEMPT"] != "1":
        raise Unsure("a run started again by hand runs every job")
    if env["HEAD_REPO"] != repo or env["BASE_REF"] != "main":
        raise Unsure("only a pull request into main from this repository's own branch carries results")
    git = Git(root)
    head = env["HEAD_SHA"]
    parents = git.parents("HEAD")
    if len(parents) != 2 or parents[1] != head:
        raise Unsure("the checkout is not the merge of this push into main")
    if git.tree("HEAD") != git.tree(head):
        raise Unsure("main has commits this branch does not hold")
    carried, runs_again = choose(
        gh, git, repo=repo, workflow=workflow, branch=env["HEAD_REF"], pull=int(env["PULL"]), run_id=int(env["RUN_ID"]), base=parents[0], head=head, now=time.time()
    )
    server = env.get("GITHUB_SERVER_URL", "https://github.com")
    for key, proof in carried.items():
        names = ", ".join(JOBS[workflow][key]["names"])
        say(f"**{names}**: not run again. Green on `{proof['sha'][:9]}` in [run {proof['run']}]({server}/{repo}/actions/runs/{proof['run']}), and nothing it reads changed since.")
    for key, reason in runs_again.items():
        say(f"{JOBS[workflow][key]['names'][0]}: runs, because {reason}.")
    return carried


def is_proof(value: object) -> bool:
    return (
        isinstance(value, dict)
        and isinstance(value.get("run"), int)
        and not isinstance(value.get("run"), bool)
        and value["run"] > 0
        and isinstance(value.get("sha"), str)
        and SHA.fullmatch(value["sha"]) is not None
    )


def refused(needs: dict[str, dict], tier: str, workflow: str) -> list[str]:
    changes = needs.get("changes") or {}
    carried: object = {}
    if changes.get("result") == "success":
        try:
            carried = json.loads((changes.get("outputs") or {}).get("carried") or "{}")
        except ValueError:
            carried = {}
    if not isinstance(carried, dict):
        carried = {}
    bad = [] if needs else ["the gate was given no jobs"]
    for key, job in needs.items():
        result = job.get("result")
        if result == "success":
            continue
        if result == "skipped" and (tier == "fast" or (key in JOBS[workflow] and is_proof(carried.get(key)))):
            continue
        bad.append(f"{key} is {result}")
    return bad


def main(argv: list[str]) -> int:
    mode = argv[0] if len(argv) == 1 else ""
    if mode == "choose":
        try:
            carried = choose_from_environment(Path.cwd())
        except Unsure as reason:
            carried = {}
            say(f"Every job runs: {reason}.")
        except Exception as error:
            carried = {}
            say(f"Every job runs: the earlier results could not be read ({type(error).__name__}).")
        with open(os.environ["GITHUB_OUTPUT"], "a", encoding="utf-8") as out:
            out.write(f"carried={json.dumps(carried, separators=(',', ':'))}\n")
        return 0
    if mode == "gate":
        needs = json.loads(os.environ["NEEDS"])
        tier = os.environ.get("TIER") or "full"
        for key, job in needs.items():
            print(f"  {key}: {job.get('result')}")
        bad = refused(needs, tier, os.environ["CARRY_WORKFLOW"])
        if bad:
            print("\n".join(bad))
            print(f"::error::The {tier} tier did not pass. A failed or cancelled job fails it, and in the full tier so does a skipped one, unless its green result was carried over from an earlier push.")
            return 1
        say(f"The {tier} tier passed.")
        return 0
    print("usage: carry_results.py choose|gate", file=sys.stderr)
    return 2


if __name__ == "__main__":
    raise SystemExit(main(sys.argv[1:]))

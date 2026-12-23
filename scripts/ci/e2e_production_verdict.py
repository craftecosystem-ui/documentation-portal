import json
import os
import re
import sys
from collections import Counter
from pathlib import Path

ALLOWED_WRITES = re.compile(r"^/api/(auth/login|usage/consent|usage/screen-events|data/visits|data/views)$")
STEP = re.compile(r" I E2E\s*: (?:phase )?(.+)$")
REQUEST = re.compile(r"--> (GET|POST|PUT|PATCH|DELETE) (https?://[^\s/]+)(/[^\s?]*)")
QUERY = re.compile(r"(https?://[^\s?\"']+)\?[^\s\"']*")
MIN_PASSED = 25


def redact(root: Path, email: str, password: str) -> list[str]:
    leaks = []
    pattern = re.compile(re.escape(email), re.I) if email else None
    for path in root.rglob("*"):
        if not path.is_file() or path.suffix not in {".txt", ".xml", ".jsonl"}:
            continue
        text = path.read_text(encoding="utf-8", errors="replace")
        if password and password in text:
            leaks.append(str(path.relative_to(root)))
            path.unlink()
            continue
        changed = pattern.sub("<publishing-account>", text) if pattern else text
        if path.name.startswith("logcat"):
            changed = QUERY.sub(r"\1?<redacted>", changed)
        if changed != text:
            path.write_text(changed, encoding="utf-8")
    return leaks


def instrumentation(root: Path) -> tuple[bool, str]:
    report = root / "instrument.txt"
    if not report.exists():
        return False, "the instrumentation wrote nothing"
    text = report.read_text(encoding="utf-8", errors="replace")
    codes = re.findall(r"^INSTRUMENTATION_STATUS_CODE: (-?\d+)", text, re.M)
    finished = "INSTRUMENTATION_CODE: -1" in text and "Process crashed" not in text
    ok = finished and codes.count("1") > 0 and codes.count("0") == codes.count("1")
    return ok, f"started={codes.count('1')} passed={codes.count('0')} failed={codes.count('-2')} finished={finished}"


def deaths(root: Path, app: str) -> list[str]:
    found = []
    for name in ("logcat-raw.txt", "logcat-crash.txt"):
        path = root / name
        if not path.exists():
            continue
        lines = path.read_text(encoding="utf-8", errors="replace").splitlines()
        for index, line in enumerate(lines):
            if f"Process: {app}, PID" in line or f">>> {app} <<<" in line or re.search(rf"ANR in {re.escape(app)}(\s|\(|$)", line):
                found.append("\n".join(lines[max(0, index - 2): index + 25]))
        if found:
            break
    return found


def writes(root: Path, host: str) -> tuple[Counter, Counter, int]:
    path = root / "logcat-raw.txt"
    allowed, refused, reads = Counter(), Counter(), 0
    if not path.exists():
        return allowed, refused, reads
    last_step = "before the first step"
    for line in path.read_text(encoding="utf-8", errors="replace").splitlines():
        step = STEP.search(line)
        if step:
            last_step = step.group(1).strip()[:80]
            continue
        match = REQUEST.search(line)
        if not match:
            continue
        method, origin, route = match.groups()
        if not route.startswith("/api/"):
            continue
        if method == "GET":
            reads += origin == f"https://{host}"
            continue
        key = f"{method} {origin}{route}"
        if origin == f"https://{host}" and ALLOWED_WRITES.match(route):
            allowed[key] += 1
        else:
            refused[f"{key} (after: {last_step})"] += 1
    return allowed, refused, reads


def main() -> int:
    root = Path(sys.argv[1])
    device = root.name
    app = os.environ["APP_ID"]
    host = os.environ["PRODUCTION_HOST"]
    failures = []
    if not root.exists():
        root.mkdir(parents=True)
    leaks = redact(root, os.environ.get("E2E_EMAIL", ""), os.environ.get("E2E_PASSWORD", ""))
    output = os.environ.get("GITHUB_OUTPUT")
    if output:
        with open(output, "a", encoding="utf-8") as handle:
            handle.write("redacted=true\n")
    failures += [f"the account password appeared in {leak}; the file was deleted" for leak in leaks]
    infrastructure = root / "infrastructure.txt"
    if infrastructure.exists():
        failures.append(f"the device could not run the journey: {infrastructure.read_text().strip()}")
    finished, counts = instrumentation(root)
    steps = []
    report = root / "screens" / "report.jsonl"
    if report.exists():
        steps = [json.loads(line) for line in report.read_text(encoding="utf-8").splitlines() if line.strip()]
    verdicts = Counter(step["verdict"] for step in steps)
    passed = sorted({step["screen"] for step in steps if step["verdict"] == "PASS"})
    failures += [f"{step['screen']}: {step['why']}" for step in steps if step["verdict"] == "FAIL"]
    if not finished and not any(step["verdict"] == "FAIL" for step in steps):
        failures.append(f"the instrumentation did not finish cleanly ({counts})")
    if len(passed) < MIN_PASSED:
        failures.append(f"only {len(passed)} screens passed; a sound run passes at least {MIN_PASSED}")
    for block in deaths(root, app):
        failures.append("the app crashed or stopped responding:\n" + block)
    allowed, refused, reads = writes(root, host)
    if reads == 0:
        failures.append(f"the app never read from {host}")
    failures += [f"write outside the allowed list: {key} x{count}" for key, count in refused.items()]
    lines = [
        f"## Android production end-to-end: {device}",
        "",
        f"Instrumentation: {counts}. Steps: " + ", ".join(f"{name} {verdicts[name]}" for name in sorted(verdicts)),
        f"Screens passed: {len(passed)}. Reads from {host}: {reads}.",
        "",
        "| Step | Screen | Verdict | Why |",
        "|---|---|---|---|",
    ]
    lines += [
        f"| {step['step']} | {step['screen']} | {step['verdict']} | {step['why'][:200]} |"
        for step in steps
        if step["verdict"] != "PASS"
    ]
    lines += ["", "Writes the app sent: " + (", ".join(f"{key} x{count}" for key, count in sorted(allowed.items())) or "none")]
    if failures:
        lines += ["", "### Failures", ""] + [f"- {failure.splitlines()[0]}" for failure in failures]
    summary = "\n".join(lines) + "\n"
    print(summary)
    for failure in failures:
        print(f"::error::{device}: {failure.splitlines()[0]}")
        if "\n" in failure:
            print(failure)
    target = os.environ.get("GITHUB_STEP_SUMMARY")
    if target:
        with open(target, "a", encoding="utf-8") as handle:
            handle.write(summary)
    return 1 if failures else 0


if __name__ == "__main__":
    sys.exit(main())

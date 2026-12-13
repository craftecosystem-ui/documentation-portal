import json
import re
import shutil
import sys
from pathlib import Path


def crashes(out: Path, app: str) -> list[str]:
    found = []
    for log in sorted(out.glob("logcat-*.txt")):
        lines = log.read_text(encoding="utf-8", errors="replace").splitlines()
        for i, line in enumerate(lines):
            if "FATAL EXCEPTION" not in line:
                continue
            block = lines[i : i + 6]
            if any(f"Process: {app}," in b for b in block):
                cause = next((b.split("): ", 1)[-1] for b in block[2:] if "Exception" in b or "Error" in b), block[-1])
                found.append(f"{log.name}: {cause.strip()[:240]}")
    return found


def journeys(out: Path) -> list[str]:
    rows = []
    pattern = re.compile(r"BaselineJourney\(\s*\d+\):\s*(.+?):\s*(reached|not reached)")
    for log in sorted(out.glob("logcat-*.txt")):
        tally: dict[str, list[int]] = {}
        for line in log.read_text(encoding="utf-8", errors="replace").splitlines():
            m = pattern.search(line)
            if m:
                seen = tally.setdefault(m.group(1), [0, 0])
                seen[0 if m.group(2) == "reached" else 1] += 1
        for step, (ok, missed) in tally.items():
            rows.append(f"| {log.stem.removeprefix('logcat-')} | {step} | {ok} | {missed} |")
    return rows


def profiles(android: Path, out: Path) -> list[str]:
    rows = []
    for f in sorted(android.glob("app/src/*/generated/baselineProfiles/*.txt")):
        rel = f.relative_to(android)
        dest = out / "profile" / rel
        dest.parent.mkdir(parents=True, exist_ok=True)
        shutil.copy2(f, dest)
        text = f.read_text(encoding="utf-8", errors="replace").splitlines()
        own = sum(1 for line in text if "com/designprototype/" in line or "com/fieldrepository/" in line)
        rows.append(f"| `{rel.as_posix()}` | {len(text)} | {own} |")
    return rows


def benchmarks(out: Path) -> list[str]:
    rows = []
    for f in sorted(out.rglob("*benchmarkData.json")):
        try:
            data = json.loads(f.read_text(encoding="utf-8"))
        except (OSError, ValueError):
            continue
        for bench in data.get("benchmarks", []):
            name = bench.get("name", "?")
            for metric, values in sorted(bench.get("metrics", {}).items()):
                rows.append(f"| {name} | {metric} | median {values.get('median', 0):.1f} | min {values.get('minimum', 0):.1f} | max {values.get('maximum', 0):.1f} |")
            for metric, values in sorted(bench.get("sampledMetrics", {}).items()):
                rows.append(f"| {name} | {metric} | P50 {values.get('P50', 0):.1f} | P90 {values.get('P90', 0):.1f} | P99 {values.get('P99', 0):.1f} |")
    return rows


def main() -> int:
    out, android, app = Path(sys.argv[1]), Path(sys.argv[2]), sys.argv[3]
    out.mkdir(parents=True, exist_ok=True)
    print("## Baseline Profile and macrobenchmarks\n")
    failed = (out / "failed.txt").read_text(encoding="utf-8").strip() if (out / "failed.txt").exists() else ""
    if failed:
        print(f"Gradle: {failed}\n")
    rows = profiles(android, out)
    print("### Generated profiles\n")
    print("\n".join(["| File | Rules | App rules |", "|---|---|---|", *rows]) if rows else "None was generated.")
    rows = benchmarks(out)
    print("\n### Macrobenchmarks\n")
    print("\n".join(["| Test | Metric | | | |", "|---|---|---|---|---|", *rows]) if rows else "No benchmark results were written.")
    rows = journeys(out)
    print("\n### Journeys\n")
    print("\n".join(["| Phase | Step | Reached | Not reached |", "|---|---|---|---|", *rows]) if rows else "No journey was logged.")
    found = crashes(out, app)
    print("\n### Crashes of the app\n")
    print("\n".join(f"- {c}" for c in found) if found else "None.")
    return 1 if found else 0


if __name__ == "__main__":
    sys.exit(main())

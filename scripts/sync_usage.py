from __future__ import annotations

import argparse
import hashlib
import shutil
import sys
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
MANIFEST = Path("shared/usage.sha256")
SHARED = (
    "backend/app/services/usage.py",
    "backend/app/services/usage_reports.py",
    "backend/app/services/usage_middleware.py",
    "backend/app/api/routes/usage.py",
    "frontend/lib/usage.ts",
    "frontend/components/usage/TermsView.tsx",
    "frontend/components/usage/UsageConsentCard.tsx",
    "frontend/components/usage/UsageConsentGate.tsx",
    "frontend/components/usage/UsageConsentNotice.tsx",
    "frontend/components/usage/UsageDashboard.tsx",
    "frontend/components/usage/usageCharts.tsx",
    "frontend/components/usage/usageChartMath.ts",
    "scripts/sync_usage.py",
)


def digest(path: Path) -> str:
    return hashlib.sha256(path.read_bytes().replace(b"\r\n", b"\n")).hexdigest()


def manifest_text(root: Path) -> str:
    return "".join(f"{digest(root / rel)}  {rel}\n" for rel in SHARED)


def check(root: Path) -> int:
    expected = (root / MANIFEST).read_text(encoding="utf-8").replace("\r\n", "\n")
    if expected != manifest_text(root):
        print("shared/usage.sha256 is out of date; run scripts/sync_usage.py --to", file=sys.stderr)
        return 1
    print("usage manifest OK")
    return 0


def copy_to(target: Path) -> int:
    text = manifest_text(ROOT)
    (ROOT / MANIFEST).write_text(text, encoding="utf-8", newline="\n")
    for rel in SHARED:
        destination = target / rel
        destination.parent.mkdir(parents=True, exist_ok=True)
        shutil.copyfile(ROOT / rel, destination)
    (target / MANIFEST).write_text(text, encoding="utf-8", newline="\n")
    if manifest_text(target) != text:
        print("the copy does not match after syncing", file=sys.stderr)
        return 1
    print(f"synced {len(SHARED)} files to {target}")
    return 0


def main() -> int:
    parser = argparse.ArgumentParser(prog="sync_usage.py")
    parser.add_argument("--to", type=Path)
    parser.add_argument("--check", action="store_true")
    args = parser.parse_args()
    if args.check:
        return check(ROOT)
    if args.to:
        return copy_to(args.to.resolve())
    (ROOT / MANIFEST).write_text(manifest_text(ROOT), encoding="utf-8", newline="\n")
    print("manifest rewritten")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())

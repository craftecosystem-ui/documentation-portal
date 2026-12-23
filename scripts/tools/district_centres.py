from __future__ import annotations

import argparse
import importlib.util
import json
import sys
from pathlib import Path
from types import ModuleType

ROOT = Path(__file__).resolve().parents[2]
ADDRESS = ROOT / "backend" / "app" / "services" / "address.py"
LINEAGE = ROOT / "backend" / "app" / "services" / "district_lineage.py"
REGISTER = ROOT / "backend" / "app" / "data" / "lgd_register.json"
CENTROIDS = ROOT / "backend" / "app" / "data" / "boundaries" / "district-centroids.json"
OUT = ROOT / "android" / "app" / "src" / "main" / "assets" / "district-centres.json"
WRITE_HINT = "Run: python scripts/tools/district_centres.py"

DISTRICT = "district"
STATE = "state"


def load(path: Path) -> ModuleType:
    spec = importlib.util.spec_from_file_location(path.stem, path)
    if spec is None or spec.loader is None:
        raise SystemExit(f"cannot load {path}")
    module = importlib.util.module_from_spec(spec)
    spec.loader.exec_module(module)
    return module


def codes_by_name() -> dict[tuple[str, str], int]:
    register = json.loads(REGISTER.read_text(encoding="utf-8"))
    states = {row["lgd"]: row["name"] for row in register["states"]}
    return {(states[row["stateLgd"]], row["name"]): row["lgd"] for row in register["districts"]}


def points_by_code() -> dict[int, tuple[float, float]]:
    raw = json.loads(CENTROIDS.read_text(encoding="utf-8"))
    return {int(code): (float(point[1]), float(point[0])) for code, point in raw.items()}


def state_centre(points: list[tuple[float, float]], state: str) -> tuple[float, float]:
    if not points:
        raise SystemExit(f"{state} has no district with a centre, so none of its districts can be placed")
    return (round(sum(p[0] for p in points) / len(points), 3), round(sum(p[1] for p in points) / len(points), 3))


def centres() -> list[dict]:
    address = load(ADDRESS)
    lineage = load(LINEAGE)
    codes = codes_by_name()
    points = points_by_code()

    def own(state: str, district: str) -> tuple[float, float] | None:
        code = codes.get((state, district))
        return points.get(code) if code is not None else None

    out = []
    for state in sorted(address.INDIAN_STATES_AND_UNION_TERRITORIES):
        names = sorted(address.DISTRICTS_BY_STATE.get(state, ()))
        known = [p for p in (own(state, name) for name in names) if p is not None]
        rows = []
        for name in names:
            point, precision = own(state, name), DISTRICT
            if point is None:
                parent = lineage.parent_for(state, name)
                point = own(state, parent) if parent else None
            if point is None:
                point, precision = state_centre(known, state), STATE
            row = {"name": name, "latitude": point[0], "longitude": point[1]}
            if precision != DISTRICT:
                row["precision"] = precision
            rows.append(row)
        out.append({"name": state, "districts": rows})
    return out


def render() -> str:
    lines = ["{", '  "states": [']
    states = centres()
    for i, state in enumerate(states):
        lines.append(f"    {{\"name\": {json.dumps(state['name'], ensure_ascii=False)}, \"districts\": [")
        rows = state["districts"]
        for j, row in enumerate(rows):
            tail = "," if j < len(rows) - 1 else ""
            lines.append("      " + json.dumps(row, ensure_ascii=False, separators=(", ", ": ")) + tail)
        lines.append("    ]}" + ("," if i < len(states) - 1 else ""))
    lines += ["  ]", "}", ""]
    return "\n".join(lines)


def main() -> int:
    parser = argparse.ArgumentParser()
    parser.add_argument("--check", action="store_true")
    args = parser.parse_args()
    text = render()
    if args.check:
        current = OUT.read_text(encoding="utf-8").replace("\r\n", "\n") if OUT.is_file() else ""
        if current != text:
            print(f"{OUT.relative_to(ROOT).as_posix()} is out of date. {WRITE_HINT}", file=sys.stderr)
            return 1
        print(f"{OUT.relative_to(ROOT).as_posix()} matches the district list and its centres.")
        return 0
    OUT.write_bytes(text.encode("utf-8"))
    print(f"Wrote {OUT.relative_to(ROOT).as_posix()}")
    return 0


if __name__ == "__main__":
    sys.exit(main())

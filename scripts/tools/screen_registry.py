from __future__ import annotations

import argparse
import json
import re
import sys
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]
REGISTRY = ROOT / "shared" / "screens.json"
REQUEST_ACTIONS = ROOT / "shared" / "analytics-actions.json"
BACKEND_COPY = ROOT / "backend" / "app" / "data" / "screens.json"
WEB_OUT = ROOT / "frontend" / "lib" / "screens" / "registry.generated.ts"
WEB_PAGES = ROOT / "frontend" / "app"
ANDROID_SOURCES = ROOT / "android" / "app" / "src" / "main" / "java"
NAME_RE = re.compile(r"^[a-z][a-z0-9_]*(\.[a-z][a-z0-9_]*)*$")
ACTION_RE = re.compile(r"^[a-z][a-z_]*$")
ROUTE_SEGMENT_RE = re.compile(r"^([a-z0-9][a-z0-9._-]*|\[[A-Za-z][A-Za-z0-9]*\])$")
RULE_SEGMENT_RE = re.compile(r"^([A-Za-z0-9._-]*\{id\}[A-Za-z0-9._-]*|[A-Za-z0-9._-]+)$")
SCREEN_KEYS = {"name", "label", "web", "android", "public"}
METHODS = ("GET", "POST", "PUT", "PATCH", "DELETE")
VISIT_ACTIONS = ("view", "resume")
MAX_NAME = 64
WRITE_HINT = "Run: python scripts/tools/screen_registry.py --write"


def android_root() -> Path:
    activities = sorted(ANDROID_SOURCES.rglob("MainActivity.kt"))
    if len(activities) != 1:
        raise SystemExit(f"expected one MainActivity.kt under {ANDROID_SOURCES}, found {len(activities)}")
    return activities[0].parent


def android_package() -> str:
    return ".".join(android_root().relative_to(ANDROID_SOURCES).parts)


def page_routes() -> list[str]:
    routes = []
    for page in WEB_PAGES.rglob("page.tsx"):
        parts = [
            part for part in page.relative_to(WEB_PAGES).parent.parts
            if not (part.startswith("(") and part.endswith(")"))
        ]
        routes.append("/" + "/".join(parts))
    return sorted(routes)


def constant_of(name: str) -> str:
    return name.replace(".", "_").upper()


def registry_problems(data: dict) -> list[str]:
    found: list[str] = []
    if data.get("contract") != "screens" or data.get("version") != 1:
        found.append("shared/screens.json must declare contract 'screens' and version 1")
    actions = data.get("actions") or []
    if len(actions) != len(set(actions)):
        found.append("an action is listed twice")
    found.extend(f"action {a!r} is not a lower-case word" for a in actions if not ACTION_RE.match(a))
    found.extend(f"the actions must include {a!r}" for a in VISIT_ACTIONS if a not in actions)
    names: set[str] = set()
    routes: dict[str, str] = {}
    constants: dict[str, str] = {}
    for screen in data.get("screens") or []:
        name = screen.get("name", "")
        if not set(screen) <= SCREEN_KEYS:
            found.append(f"{name!r} has keys other than {sorted(SCREEN_KEYS)}")
        if not isinstance(name, str) or not NAME_RE.match(name) or len(name) > MAX_NAME:
            found.append(f"{name!r} is not a dotted lower-case screen name of at most {MAX_NAME} characters")
            continue
        if name in names:
            found.append(f"{name!r} is registered twice")
        names.add(name)
        constant = constant_of(name)
        if constant in constants and constants[constant] != name:
            found.append(f"{name!r} and {constants[constant]!r} give the same Android name {constant}")
        constants[constant] = name
        if not str(screen.get("label", "")).strip():
            found.append(f"{name!r} has no label")
        if not isinstance(screen.get("android"), bool):
            found.append(f"{name!r}: android must be true or false")
        if "public" in screen and not isinstance(screen["public"], bool):
            found.append(f"{name!r}: public must be true or false")
        web = screen.get("web")
        if not isinstance(web, list):
            found.append(f"{name!r}: web must be a list of page routes")
            continue
        if not web and not screen.get("android"):
            found.append(f"{name!r} is on neither web nor Android")
        for route in web:
            if not isinstance(route, str) or not route.startswith("/") or (
                route != "/" and not all(ROUTE_SEGMENT_RE.match(part) for part in route.split("/")[1:])
            ):
                found.append(f"{route!r} on {name!r} is not a page route like /artisans/[id]")
            if route in routes:
                found.append(f"{route!r} is registered for both {routes[route]!r} and {name!r}")
            routes[route] = name
    pages = set(page_routes())
    found.extend(
        f"frontend/app{route}/page.tsx has no screen name: add {route!r} to a screen in shared/screens.json"
        for route in sorted(pages - set(routes))
    )
    found.extend(
        f"{route!r} on {routes[route]!r} has no page.tsx under frontend/app"
        for route in sorted(set(routes) - pages)
    )
    return found


def request_problems(rules: dict, actions: list[str]) -> list[str]:
    found: list[str] = []
    if not isinstance(rules, dict) or set(rules) != {"ignoredRequests", "requestRules"}:
        return ["shared/analytics-actions.json must hold ignoredRequests and requestRules, nothing else"]
    seen: set[tuple[str, str]] = set()
    last_params = -1
    for kind in ("ignoredRequests", "requestRules"):
        for row in rules[kind]:
            keys = {"method", "route", "action"} if kind == "requestRules" else {"method", "route"}
            if not isinstance(row, dict) or set(row) != keys:
                found.append(f"{kind} entry {row!r} must have exactly {sorted(keys)}")
                continue
            method, route = row["method"], row["route"]
            if method not in METHODS:
                found.append(f"{kind} {route}: method {method!r} is not one of {METHODS}")
            if not isinstance(route, str) or not route.startswith("/") or not all(
                RULE_SEGMENT_RE.match(part) for part in route[1:].split("/")
            ):
                found.append(f"{kind} {route!r} is not an API route template with {{id}} for each parameter")
                continue
            if (method, route) in seen:
                found.append(f"{kind} repeats {method} {route}")
            seen.add((method, route))
            if kind == "requestRules":
                if row["action"] not in actions or row["action"] in VISIT_ACTIONS:
                    found.append(f"requestRules {method} {route} names {row['action']!r}, which is not an action of shared/screens.json")
                params = route.count("{id}")
                if params < last_params:
                    found.append(f"requestRules {method} {route} comes after a rule with more parameters; keep literal routes first")
                last_params = params
    return found


def android_problems(data: dict) -> list[str]:
    root = android_root()
    generated = {root / "analytics" / "ScreenId.kt", root / "analytics" / "RequestActions.kt"}
    sources = "\n".join(
        path.read_bytes().decode("utf-8", errors="replace")
        for path in ANDROID_SOURCES.rglob("*.kt")
        if path not in generated
    )
    named = set(re.findall(r"\bScreenId\.([A-Z][A-Z0-9_]*)\b", sources))
    on_android = {constant_of(s["name"]) for s in data.get("screens") or [] if s.get("android")}
    unnamed = [
        f"{s['name']!r} is marked android but no Android code names ScreenId.{constant_of(s['name'])}: "
        "add its branch in analytics/ScreenNames.kt or set android to false"
        for s in data.get("screens") or []
        if s.get("android") and constant_of(s["name"]) not in named
    ]
    unmarked = [
        f"Android code names ScreenId.{constant} but no screen marked android gives it: "
        "mark that screen android in shared/screens.json or name another screen"
        for constant in sorted(named - on_android)
    ]
    return unnamed + unmarked


def listed(items: list[str], indent: str) -> list[str]:
    return [f"{indent}{item}," for item in items[:-1]] + [f"{indent}{item}" for item in items[-1:]]


def web_text(data: dict, rules: dict) -> str:
    named = [s for s in data["screens"] if s.get("web")]
    return "\n".join([
        "export const SCREEN_ACTIONS = [",
        *listed([json.dumps(action) for action in data["actions"]], "  "),
        "] as const;",
        "",
        "export type ScreenAction = (typeof SCREEN_ACTIONS)[number];",
        "",
        "export const SCREEN_NAMES = [",
        *listed([json.dumps(s["name"]) for s in named], "  "),
        "] as const;",
        "",
        "export type ScreenName = (typeof SCREEN_NAMES)[number];",
        "",
        "export const SCREEN_ROUTES: ReadonlyArray<readonly [string, ScreenName]> = [",
        *listed([f"[{json.dumps(route)}, {json.dumps(s['name'])}]" for s in named for route in s["web"]], "  "),
        "];",
        "",
        "export const PUBLIC_SCREENS: ReadonlySet<ScreenName> = new Set<ScreenName>([",
        *listed([json.dumps(s["name"]) for s in named if s.get("public")], "  "),
        "]);",
        "",
        "export const IGNORED_REQUESTS: ReadonlyArray<readonly [string, string]> = [",
        *listed([f"[{json.dumps(row['method'])}, {json.dumps(row['route'])}]" for row in rules["ignoredRequests"]], "  "),
        "];",
        "",
        "export const REQUEST_RULES: ReadonlyArray<readonly [string, string, ScreenAction]> = [",
        *listed(
            [f"[{json.dumps(r['method'])}, {json.dumps(r['route'])}, {json.dumps(r['action'])}]" for r in rules["requestRules"]],
            "  ",
        ),
        "];",
        "",
    ])


def android_ids(data: dict) -> str:
    screens = [s for s in data["screens"] if s.get("android")]
    return "\n".join([
        f"package {android_package()}.analytics",
        "",
        "enum class ScreenId(val wire: String) {",
        *listed([f'{constant_of(s["name"])}("{s["name"]}")' for s in screens], "    "),
        "}",
        "",
        "enum class ScreenAction(val wire: String) {",
        *listed([f'{constant_of(action)}("{action}")' for action in data["actions"]], "    "),
        "}",
        "",
    ])


def android_rules(rules: dict) -> str:
    return "\n".join([
        f"package {android_package()}.analytics",
        "",
        "internal object RequestActions {",
        "    val IGNORED: List<Pair<String, String>> = listOf(",
        *listed([f'"{row["method"]}" to "{row["route"]}"' for row in rules["ignoredRequests"]], "        "),
        "    )",
        "",
        "    val RULES: List<Pair<Pair<String, String>, ScreenAction>> = listOf(",
        *listed(
            [f'("{r["method"]}" to "{r["route"]}") to ScreenAction.{constant_of(r["action"])}' for r in rules["requestRules"]],
            "        ",
        ),
        "    )",
        "}",
        "",
    ])


def outputs(raw: str, data: dict, rules: dict) -> dict[Path, str]:
    analytics = android_root() / "analytics"
    return {
        BACKEND_COPY: raw,
        WEB_OUT: web_text(data, rules),
        analytics / "ScreenId.kt": android_ids(data),
        analytics / "RequestActions.kt": android_rules(rules),
    }


def read_text(path: Path) -> str | None:
    return path.read_bytes().decode("utf-8").replace("\r\n", "\n") if path.is_file() else None


def main() -> int:
    parser = argparse.ArgumentParser(description="Check or regenerate the screen registry and its copies.")
    mode = parser.add_mutually_exclusive_group(required=True)
    mode.add_argument("--check", action="store_true", help="fail when a page, a screen or a copy is out of step")
    mode.add_argument("--write", action="store_true", help="rewrite the generated copies")
    args = parser.parse_args()

    raw = REGISTRY.read_bytes().decode("utf-8").replace("\r\n", "\n")
    data = json.loads(raw)
    rules = json.loads(REQUEST_ACTIONS.read_bytes().decode("utf-8"))
    found = registry_problems(data) + request_problems(rules, data.get("actions") or [])
    if found:
        print("\n".join(found), file=sys.stderr)
        return 1
    for path, text in outputs(raw, data, rules).items():
        if args.write:
            path.parent.mkdir(parents=True, exist_ok=True)
            path.write_text(text, encoding="utf-8", newline="\n")
        elif read_text(path) != text:
            found.append(f"{path.relative_to(ROOT).as_posix()} is stale. {WRITE_HINT}")
    found.extend(android_problems(data))
    if found:
        print("\n".join(found), file=sys.stderr)
        return 1
    screens = data["screens"]
    web = sum(1 for s in screens if s.get("web"))
    android = sum(1 for s in screens if s.get("android"))
    print(
        f"screen registry OK: {len(screens)} screens, {web} on web covering {len(page_routes())} pages, "
        f"{android} on Android, {len(rules['requestRules'])} request rules"
    )
    return 0


if __name__ == "__main__":
    raise SystemExit(main())

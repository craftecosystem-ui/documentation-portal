from __future__ import annotations

import json
import re
from pathlib import Path

REPO = Path(__file__).resolve().parents[2]
REGISTRY = json.loads((REPO / "shared" / "questionnaire-features.json").read_text(encoding="utf-8"))
FEATURES = REGISTRY["features"]
DR, FR = "designer-portal", "documentation-portal"
HERE = DR if (REPO / "android" / "app" / "src" / "main" / "java" / "com" / "designprototype").is_dir() else FR
def test_the_registry_lists_every_row_of_the_matrix_once() -> None:
    ids = [f["id"] for f in FEATURES]
    assert len(ids) == len(set(ids)), "a feature id is listed twice"
    wanted = {f"A{n}" for n in range(1, 21)} | {f"B{n}" for n in range(1, 41)} | {f"C{n}" for n in range(1, 11)} | {f"D{n}" for n in range(1, 5)}
    assert wanted <= set(ids), f"missing from the registry: {sorted(wanted - set(ids))}"
    assert REGISTRY["clients"] == {"dr-web": DR, "dr-android": DR, "fr-web": FR, "fr-android": FR}


def _mounted() -> set[tuple[str, str]]:
    from app.api.router import api_router

    try:
        from fastapi.routing import iter_route_contexts

        routes = list(iter_route_contexts(api_router.routes))
    except ImportError:
        routes = list(api_router.routes)
    have = set()
    for route in routes:
        path = re.sub(r"\{[^}]+\}", "{}", getattr(route, "path", ""))
        path = path.removeprefix("/api")
        for method in getattr(route, "methods", None) or ():
            have.add((method, path))
    return have


def test_every_built_feature_is_served_by_this_portal() -> None:
    have = _mounted()
    missing = []
    for f in FEATURES:
        if f["server"][HERE] == "built" or REGISTRY.get("unifiedRelease"):
            for entry in f["api"][HERE]:
                method, path = entry.split(" ", 1)
                if (method, re.sub(r"\{[^}]+\}", "{}", path)) not in have:
                    missing.append(f"{f['id']}: {entry}")
        if REGISTRY.get("unifiedRelease"):
            assert f["server"][HERE] == "built", f"{f['id']} is not built in {HERE}"
    assert not missing, f"routes the registry says {HERE} serves but it does not: {missing}"

from __future__ import annotations

import re
from pathlib import Path

import pytest


ROOT = Path(__file__).resolve().parents[2]

DIMENSIONS = ("lengthInches", "breadthInches", "heightInches")

def _android_region(name: str) -> str:
    path = ROOT / "android/app/src/main/java/com/fieldrepository/app/MainActivity.kt"
    lines = path.read_bytes().decode("utf-8", errors="replace").splitlines()
    start = next(i for i, line in enumerate(lines) if line.strip().startswith(f"private fun {name}("))
    end = next(
        i
        for i, line in enumerate(lines[start + 1 :], start=start + 1)
        if line.strip().startswith("private fun ")
    )
    return "\n".join(lines[start:end])


def _web(form: str) -> str:
    return (ROOT / "frontend/components/forms" / form).read_text(encoding="utf-8")


def _between(source: str, opener: str, closer: str) -> str:
    at = source.index(opener)
    return source[at : source.index(closer, at)]


_WEB_BUILDERS = {"ToolForm.tsx": "export function toolBody(", "ProductForm.tsx": "export function productBody("}


def _web_map(form: str) -> str:
    builder = _WEB_BUILDERS[form]
    assert builder.split()[-1] in _web(form), (
        f"{form} no longer builds its body with {builder.split()[-1]}"
    )
    payloads = (ROOT / "frontend/lib/recordPayloads.ts").read_text(encoding="utf-8")
    return _between(payloads[payloads.index(builder):], "measurementMethodsFor(ctx.accepted, {", "})")


def _android_map(form: str) -> str:
    return _between(_android_region(form), "markers.body(", "),")


@pytest.mark.parametrize(
    ("where", "reader"),
    [
        ("web ToolForm", lambda: _web_map("ToolForm.tsx")),
        ("android ToolForm", lambda: _android_map("ToolForm")),
        ("android ProductForm", lambda: _android_map("ProductForm")),
    ],
)
def test_no_map_names_a_column_the_server_would_refuse(where: str, reader) -> None:
    body = reader()
    keys = set(re.findall(r'"([A-Za-z]+)"\s+to\s', body))
    keys |= set(re.findall(r"(?:^|[{,])\s*([A-Za-z]+)\s*[:,}]", body))
    keys.discard("mapOf")
    keys.discard("accepted")
    stray = {key for key in keys if key not in DIMENSIONS}
    assert not stray, (
        f"{where} names {sorted(stray)} in the marker map. Only {', '.join(DIMENSIONS)} may be "
        f"named: the server refuses anything else by name and the save fails whole."
    )

from __future__ import annotations

import os
from collections.abc import Iterable
from pathlib import Path

PACKAGE_ROOT = Path(__file__).resolve().parents[2]


def env_file_candidates() -> tuple[Path, ...]:
    return (Path(".env"), PACKAGE_ROOT / ".env")


def read_env_file(names: Iterable[str]) -> dict[str, str]:
    wanted = set(names)
    found: dict[str, str] = {}
    for candidate in env_file_candidates():
        try:
            if not candidate.is_file():
                continue
            text = candidate.read_text(encoding="utf-8", errors="replace")
        except OSError:
            continue
        for line in text.splitlines():
            stripped = line.strip()
            if not stripped or stripped.startswith("#") or "=" not in stripped:
                continue
            key, _, value = stripped.partition("=")
            key = key.strip()
            if key not in wanted or key in found:
                continue
            found[key] = value.strip().strip("\"'")
        if found:
            break
    return found


def merged_environment(names: Iterable[str]) -> dict[str, str]:
    wanted = tuple(names)
    merged = dict(read_env_file(wanted))
    for name in wanted:
        value = os.environ.get(name)
        if value is not None:
            merged[name] = value
    return merged

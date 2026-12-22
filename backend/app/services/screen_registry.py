from __future__ import annotations

import json
from dataclasses import dataclass
from functools import lru_cache
from pathlib import Path
from types import MappingProxyType

REGISTRY_FILE = Path(__file__).resolve().parents[1] / "data" / "screens.json"

SCREEN_CLIENTS: tuple[str, ...] = ("web", "android")

VIEW_ACTION = "view"

VISIT_ACTIONS: frozenset[str] = frozenset({VIEW_ACTION, "resume"})


@dataclass(frozen=True, slots=True)
class RegisteredScreen:
    name: str
    label: str
    public: bool


@dataclass(frozen=True, slots=True)
class ScreenRegistry:
    actions: tuple[str, ...]
    screens: MappingProxyType[str, RegisteredScreen]

    def names(self) -> list[str]:
        return list(self.screens)

    def find(self, name: str) -> RegisteredScreen | None:
        return self.screens.get(name)

    def knows(self, name: str) -> bool:
        return name in self.screens

    def label(self, name: str) -> str:
        found = self.screens.get(name)
        return found.label if found is not None else name

    @property
    def counted_actions(self) -> tuple[str, ...]:
        return tuple(action for action in self.actions if action not in VISIT_ACTIONS)


@lru_cache(maxsize=1)
def screen_registry() -> ScreenRegistry:
    data = json.loads(REGISTRY_FILE.read_text(encoding="utf-8"))
    return ScreenRegistry(
        actions=tuple(data["actions"]),
        screens=MappingProxyType(
            {
                row["name"]: RegisteredScreen(
                    name=row["name"], label=row["label"], public=bool(row.get("public", False))
                )
                for row in data["screens"]
            }
        ),
    )

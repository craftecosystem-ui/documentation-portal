from __future__ import annotations

from types import SimpleNamespace
from typing import Any


class _Empty:
    async def find_unique(self, **_kwargs: Any) -> None:
        return None


NO_RECORDINGS = SimpleNamespace(mediafile=_Empty(), transcriberecording=_Empty())

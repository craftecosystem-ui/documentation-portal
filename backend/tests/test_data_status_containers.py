from __future__ import annotations

import asyncio
from typing import Any

import pytest

from app.api.routes import data_browser
from app.api.routes.data_browser import Scope

VISIBLE = {"createdById": "u1"}
FILTERED = Scope(
    records={"AND": [VISIBLE, {"status": "APPROVED"}]},
    media={"AND": [VISIBLE, {"status": "APPROVED"}]},
    visible=VISIBLE,
)


class _Seen(Exception):
    pass


@pytest.mark.parametrize(
    "path",
    [
        "by-workshop/w1",
        "by-workshop/w1/crafts",
        "by-uploader/w1",
    ],
)
def test_a_status_filter_never_hides_the_container_itself(monkeypatch, path):
    seen: list[Any] = []

    async def require(_delegate: Any, _rec_id: str, _what: str, include: Any = None, scope_where: Any = None) -> Any:
        seen.append(scope_where)
        raise _Seen()

    monkeypatch.setattr(data_browser, "_require", require)
    with pytest.raises(_Seen):
        asyncio.run(data_browser._list_level(path, FILTERED))
    assert seen == [VISIBLE]

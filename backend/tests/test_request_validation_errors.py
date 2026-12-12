from __future__ import annotations

import asyncio
import logging
from types import SimpleNamespace
from typing import Any

import pytest
from fastapi import FastAPI, HTTPException
from fastapi.exceptions import RequestValidationError
from fastapi.testclient import TestClient
from pydantic import Field, ValidationError

from app.core.validation_errors import (
    install_validation_handler,
)
from app.schemas.common import APIModel, LocationInput
from app.schemas.record_names import (
    ARTISAN_NAME_REQUIRED,
    CRAFT_NAME_REQUIRED,
    PLACE_REQUIRED,
)
from app.schemas.records import ToolCreate, ToolUpdate
from app.services.record_names import fill_linked_names

PII_LIKE = "Rukhsana Begum 9876543210"
LOCATION = {"latitude": 27.1767, "longitude": 78.0081, "state": "Uttar Pradesh", "district": "Agra"}


class _Form(APIModel):
    title: str = Field(min_length=1, max_length=20)
    craftName: str | None = Field(default=None, min_length=1)
    remarks: str | None = None
    count: int | None = Field(default=None, ge=0)
    when: Any = None
    location: LocationInput | None = None


def _android_tool(**overrides: Any) -> dict[str, Any]:
    body: dict[str, Any] = {
        "craftName": "",
        "place": "Agra",
        "artisanName": "",
        "toolkitName": "Pietra Dura Chisel",
        "craftIds": ["crf_agra"],
        "artisanIds": ["art_fahim", "art_moin"],
        "location": dict(LOCATION),
    }
    body.update(overrides)
    return body


def test_a_blank_optional_string_becomes_none():
    form = _Form.model_validate({"title": "Kiln", "craftName": "", "remarks": "   "})
    assert form.craftName is None
    assert form.remarks is None
    assert form.model_dump(exclude_unset=True) == {
        "title": "Kiln",
        "craftName": None,
        "remarks": None,
    }


@pytest.mark.parametrize("blank", ["", "   ", "\t\n"])
def test_a_blank_required_string_still_fails_as_empty(blank):
    with pytest.raises(ValidationError) as refusal:
        _Form.model_validate({"title": blank})
    errors = refusal.value.errors()
    assert [(e["type"], e["loc"]) for e in errors] == [("string_too_short", ("title",))]


def test_extra_keys_are_still_forbidden():
    with pytest.raises(ValidationError) as refusal:
        _Form.model_validate({"title": "Kiln", "bogus": ""})
    assert refusal.value.errors()[0]["type"] == "extra_forbidden"


def test_the_0_0_2_android_tool_body_validates_with_blank_names():
    tool = ToolCreate.model_validate(_android_tool())
    assert tool.craftName is None
    assert tool.artisanName is None
    assert tool.place == "Agra"
    assert tool.craftIds == ["crf_agra"]


def test_a_tool_with_neither_names_nor_links_names_every_missing_choice():
    with pytest.raises(ValidationError) as refusal:
        ToolCreate.model_validate(_android_tool(craftIds=[], artisanIds=[], place=" "))
    message = str(refusal.value)
    assert CRAFT_NAME_REQUIRED in message
    assert ARTISAN_NAME_REQUIRED in message
    assert PLACE_REQUIRED in message


def test_a_blank_remark_on_patch_is_an_explicit_clear():
    assert ToolUpdate.model_validate({"remarks": ""}).model_dump(exclude_unset=True) == {
        "remarks": None
    }
    assert ToolUpdate.model_validate({"craftName": " "}).model_dump(exclude_unset=True) == {
        "craftName": None
    }
    assert ToolUpdate.model_validate({}).model_dump(exclude_unset=True) == {}


class _Rows:
    def __init__(self, rows: dict[str, Any]):
        self.rows = rows
        self.asked: list[dict[str, Any]] = []

    async def find_unique(self, where: dict[str, Any], **kwargs: Any) -> Any:
        self.asked.append({"where": where, **kwargs})
        return self.rows.get(where["id"])


def _client() -> SimpleNamespace:
    return SimpleNamespace(
        craft=_Rows(
            {
                "crf_agra": SimpleNamespace(id="crf_agra", name="Agra Marble Inlay"),
                "crf_blank": SimpleNamespace(id="crf_blank", name=" "),
            }
        ),
        artisan=_Rows(
            {
                "art_fahim": SimpleNamespace(
                    id="art_fahim", name="Fahim", place="Agra", location=None
                ),
                "art_village": SimpleNamespace(
                    id="art_village",
                    name="Moin Khan",
                    place="",
                    location=SimpleNamespace(village="Tajganj", district="Agra"),
                ),
                "art_district": SimpleNamespace(
                    id="art_district",
                    name="Asif",
                    place=" ",
                    location=SimpleNamespace(village=None, district="Agra"),
                ),
                "art_nowhere": SimpleNamespace(
                    id="art_nowhere", name="Nobody", place="", location=None
                ),
            }
        ),
    )


def _fill(data: dict[str, Any], **kwargs: Any) -> dict[str, Any]:
    return asyncio.run(
        fill_linked_names(data, client=kwargs.pop("client", None) or _client(), **kwargs)
    )


def test_missing_names_are_derived_from_the_linked_craft_and_artisan():
    data = _fill({"craftId": "crf_agra", "artisanId": "art_fahim"})
    assert (data["craftName"], data["artisanName"], data["place"]) == (
        "Agra Marble Inlay",
        "Fahim",
        "Agra",
    )


def test_sent_names_are_never_overwritten_and_nothing_is_read():
    client = _client()
    data = _fill(
        {
            "craftId": "crf_agra",
            "artisanId": "art_fahim",
            "craftName": "Pietra Dura",
            "artisanName": "F. Q.",
            "place": "Tajganj",
        },
        client=client,
    )
    assert (data["craftName"], data["artisanName"], data["place"]) == (
        "Pietra Dura",
        "F. Q.",
        "Tajganj",
    )
    assert client.craft.asked == [] and client.artisan.asked == []


@pytest.mark.parametrize(
    ("data", "message"),
    [
        ({"artisanName": "Y", "place": "Z"}, CRAFT_NAME_REQUIRED),
        ({"craftName": "X", "artisanName": "Y"}, PLACE_REQUIRED),
        (
            {"craftName": "X", "artisanName": "Y", "artisanId": "art_nowhere"},
            "The chosen artisan has no place on file.",
        ),
    ],
)
def test_an_underivable_name_is_a_readable_422_and_never_a_500(data, message):
    with pytest.raises(HTTPException) as refusal:
        _fill(dict(data))
    assert refusal.value.status_code == 422
    assert isinstance(refusal.value.detail, str)
    assert refusal.value.detail.startswith(message)


def _app() -> FastAPI:
    app = FastAPI()
    install_validation_handler(app)

    @app.post("/api/things/{thing_id}")
    async def save(thing_id: str, payload: _Form) -> dict[str, Any]:
        return {"id": thing_id, "craftName": payload.craftName}

    @app.post("/api/manual")
    async def manual() -> None:
        raise RequestValidationError(
            [
                {
                    "type": "dict_type",
                    "loc": ("body",),
                    "msg": "An object is expected",
                    "input": PII_LIKE,
                }
            ]
        )

    return app


def test_the_handler_answers_with_the_human_shape_and_logs_paths_not_values(caplog):
    caplog.set_level(logging.WARNING, logger="app.validation")
    client = TestClient(_app())
    response = client.post(
        "/api/things/rec-secret-id-42",
        json={
            "title": "   ",
            "remarks": PII_LIKE,
            "bogus": PII_LIKE,
            "location": {"latitude": PII_LIKE, "longitude": 1},
        },
    )

    assert response.status_code == 422
    body = response.json()
    assert body["code"] == "validation_failed"
    fields = [entry["field"] for entry in body["detail"]]
    assert "title" in fields and "bogus" in fields and "location.latitude" in fields
    assert body["message"].startswith("Title can't be empty.")
    for entry in body["detail"]:
        assert set(entry) == {"type", "loc", "field", "label", "msg"}
    assert PII_LIKE not in response.text

    lines = [r.getMessage() for r in caplog.records if r.name == "app.validation"]
    assert len(lines) == 1
    line = lines[0]
    assert line.startswith("validation failed: POST /api/things/{thing_id} [")
    assert "body.title string_too_short" in line
    assert "body.bogus extra_forbidden" in line
    assert "body.location.latitude float_parsing" in line
    assert PII_LIKE not in line
    assert "rec-secret-id-42" not in line
    assert all(r.levelno == logging.WARNING for r in caplog.records if r.name == "app.validation")


def test_a_malformed_json_body_is_one_readable_sentence():
    response = TestClient(_app()).post(
        "/api/things/x", content=b"{not json", headers={"content-type": "application/json"}
    )
    assert response.status_code == 422
    assert response.json()["message"] == "The request body isn't valid JSON."

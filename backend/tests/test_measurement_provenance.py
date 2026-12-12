import ast
import asyncio
import dataclasses
import math
from pathlib import Path
from types import SimpleNamespace

import pytest

from app.services import ai
from app.services.measurement_provenance import (
    DIMENSION_FIELDS,
    MARKER_BODY_KEY,
    MARKER_CONFIDENCE_KEY,
    UNRECORDED,
    MeasurementMethod,
    method_stamps,
    provenance_of_marker,
    self_reported_confidence,
    vision_model_provenance,
)
from app.services.records import merge_field_provenance

BACKEND = Path(__file__).resolve().parents[1]
MODEL_ID = "gemini-3.5-flash-lite"


def assert_sentence(text: str) -> None:
    assert text and text.strip(), "a refusal must say something"
    assert len(text) > 30, f"too terse to be an explanation: {text!r}"
    assert text.rstrip().endswith("."), f"not a sentence: {text!r}"
    assert "code " not in text.lower(), f"names an error code: {text!r}"


def test_a_confidence_off_the_scale_is_dropped_and_never_clamped():
    for off_scale in (1.5, -0.2, 7, 100):
        assert self_reported_confidence({"confidence": off_scale}) is None


def test_a_boolean_confidence_is_not_a_confidence_of_one():
    assert self_reported_confidence({"confidence": True}) is None
    assert self_reported_confidence({"confidence": False}) is None


def test_nan_and_infinity_are_not_confidences():
    assert self_reported_confidence({"confidence": math.nan}) is None
    assert self_reported_confidence({"confidence": math.inf}) is None
    assert self_reported_confidence({"confidence": -math.inf}) is None


def test_no_code_path_anywhere_in_this_backend_can_set_the_calibrated_flag_true():
    checked = 0
    offenders: list[str] = []

    def _verify(where: str, line: int, node: ast.AST) -> None:
        nonlocal checked
        checked += 1
        if not (isinstance(node, ast.Constant) and node.value is False):
            offenders.append(f"{where}:{line}: {ast.dump(node)[:120]}")

    for path in sorted((BACKEND / "app").rglob("*.py")):
        text = path.read_text(encoding="utf-8")
        if "confidenceIsCalibrated" not in text:
            continue
        where = str(path.relative_to(BACKEND))
        for node in ast.walk(ast.parse(text, filename=str(path))):
            if isinstance(node, ast.Dict):
                for key, value in zip(node.keys, node.values):
                    if isinstance(key, ast.Constant) and key.value == "confidenceIsCalibrated":
                        _verify(where, key.lineno, value)
            elif isinstance(node, ast.keyword) and node.arg == "confidenceIsCalibrated":
                _verify(where, node.value.lineno, node.value)
            elif isinstance(node, ast.Assign):
                for target in node.targets:
                    if (
                        isinstance(target, ast.Subscript)
                        and isinstance(target.slice, ast.Constant)
                        and target.slice.value == "confidenceIsCalibrated"
                    ):
                        _verify(where, node.lineno, node.value)

    assert offenders == [], f"confidenceIsCalibrated is set to something other than False: {offenders}"
    assert checked == 1, f"expected exactly one writer of the calibrated flag, found {checked}"


def test_a_client_cannot_store_a_confidence_the_scale_does_not_have():
    for lie in (7, True, "high", None, -1):
        assert (
            provenance_of_marker(
                {"method": "VISION_MODEL", MARKER_CONFIDENCE_KEY: lie}
            ).self_reported_confidence
            is None
        )
    assert (
        provenance_of_marker(
            {"method": "VISION_MODEL", MARKER_CONFIDENCE_KEY: 0.55}
        ).self_reported_confidence
        == 0.55
    )


def test_a_provenance_cannot_be_edited_after_the_fact():
    with pytest.raises(dataclasses.FrozenInstanceError):
        vision_model_provenance({}, provider="gemini", model_id=MODEL_ID).provider = "openai"


def test_every_dimension_a_save_touches_states_a_method_even_when_nobody_declared_one():
    stamps = method_stamps(
        {"lengthInches": {"method": "VISION_MODEL", "provider": "gemini", "modelId": MODEL_ID}},
        fields=["lengthInches", "breadthInches", "remarks"],
    )
    assert stamps == {
        "breadthInches": {"method": "UNRECORDED"},
        "lengthInches": {
            "method": "VISION_MODEL",
            "methodProvider": "gemini",
            "methodModelId": MODEL_ID,
        },
    }


class _Response:
    def __init__(self, payload: dict) -> None:
        self.status_code = 200
        self.headers: dict[str, str] = {}
        self.text = ""
        self._payload = payload

    def json(self) -> dict:
        return self._payload

    def raise_for_status(self) -> None:
        return None


@pytest.fixture
def gemini(monkeypatch: pytest.MonkeyPatch):
    def install(model_json: str):
        payload = {"candidates": [{"content": {"parts": [{"text": model_json}]}}]}
        monkeypatch.setattr(ai.requests, "post", lambda *a, **k: _Response(payload))
        monkeypatch.setattr(ai.managed_secrets, "peek_secret", lambda name: "key")
        monkeypatch.setattr(ai.managed_secrets, "gemini_key_pool", lambda: ["key"])

        async def _primed() -> None:
            return None

        monkeypatch.setattr(ai.managed_secrets, "refresh_if_stale", _primed)

    return install


class _DatabaseTouched(Exception):
    pass


class _Tripwire:
    def __getattr__(self, name: str):
        raise _DatabaseTouched(name)


_CALLER: dict[str, object] = {"user": None}


def _person(role: str):
    return SimpleNamespace(id="usr_1", email="x@example.test", name="Test", role=role)


@pytest.fixture
def api(monkeypatch):
    import sys

    import httpx
    from fastapi import FastAPI

    import app.core.db as core_db
    from app.api.routes import media as routes
    from app.core import deps

    tripwire = _Tripwire()
    real_db = core_db.db
    monkeypatch.setattr(core_db, "db", tripwire)
    for module in list(sys.modules.values()):
        if (
            getattr(module, "__name__", "").startswith("app.")
            and getattr(module, "db", None) is real_db
        ):
            monkeypatch.setattr(module, "db", tripwire)

    seen = SimpleNamespace(provider_calls=[])
    state = SimpleNamespace(
        result={
            "available": True,
            "status": "COMPLETED",
            "analysis": {"valueInches": 12.5, "confidence": 0.8},
            "method": "VISION_MODEL",
            "provider": "gemini",
            "modelId": MODEL_ID,
            "selfReportedConfidence": 0.8,
            "confidenceIsCalibrated": False,
            "requiresAcceptance": True,
            "methodMarker": {"method": "VISION_MODEL", "provider": "gemini", "modelId": MODEL_ID},
        }
    )

    async def _analyze(content, filename, mime, settings, dimension=None, **_kwargs):
        seen.provider_calls.append((len(content), filename, mime, dimension))
        return dict(state.result)

    monkeypatch.setattr(routes, "analyze_measurement_image_bytes", _analyze)

    app = FastAPI()
    app.include_router(routes.router, prefix="/api")
    app.dependency_overrides[deps.get_current_user] = lambda: _CALLER["user"]

    def call(role: str, method: str, path: str, body=None, files=None):
        _CALLER["user"] = _person(role)

        async def run():
            transport = httpx.ASGITransport(app=app)
            async with httpx.AsyncClient(
                transport=transport, base_url="http://measurement.test"
            ) as client:
                response = await client.request(
                    method, f"/api{path}", json=body if files is None else None, files=files
                )
            payload = response.json() if response.content else {}
            detail = payload.get("detail", payload) if isinstance(payload, dict) else payload
            return SimpleNamespace(
                reached=False,
                status_code=response.status_code,
                detail=str(detail),
                body=payload,
            )

        try:
            return asyncio.run(run())
        except _DatabaseTouched:
            return SimpleNamespace(reached=True, status_code=None, detail="", body={})

    yield SimpleNamespace(call=call, seen=seen, state=state, routes=routes)
    _CALLER["user"] = None


def _grid(size: int = 64, mime: str = "image/jpeg"):
    return {"file": ("grid.jpg", b"\xff" * size, mime)}


def test_the_reader_writes_nothing(api):
    outcome = api.call("RESEARCHER", "POST", "/media/analyze-measurement", files=_grid())
    assert outcome.reached is False, "the reader touched the database"
    assert outcome.status_code == 200


class _Row:
    def __init__(self, **columns):
        self.__dict__.update(columns)

    def __getattr__(self, name):
        return None


def _saver():
    return SimpleNamespace(id="usr_7", name="R. Menon")


_LOCATION = {"latitude": 23.24, "longitude": 69.66, "state": "Gujarat", "district": "Kachchh"}


def _machine_marker(**overrides):
    marker = {
        "method": "VISION_MODEL",
        "provider": "gemini",
        "modelId": MODEL_ID,
        MARKER_CONFIDENCE_KEY: 0.8,
    }
    marker.update(overrides)
    return marker


def _machine_stamp():
    return {
        "by": "usr_7",
        "byName": "R. Menon",
        "at": "2026-09-01T00:00:00+00:00",
        "method": "VISION_MODEL",
        "methodProvider": "gemini",
        "methodModelId": MODEL_ID,
        "methodConfidence": 0.8,
    }


def _stored_provenance(new_data):
    wrapper = new_data["extraMetadata"]
    stored = getattr(wrapper, "data", wrapper)
    return stored["fieldProvenance"]


def test_the_marker_never_reaches_the_database_as_a_column():
    new_data = {"lengthInches": "8.5", MARKER_BODY_KEY: {"lengthInches": _machine_marker()}}

    merge_field_provenance(new_data, _saver())

    assert MARKER_BODY_KEY not in new_data
    assert MARKER_BODY_KEY not in _stored_provenance(new_data)


def test_every_changed_field_gets_its_own_stamp_and_not_one_shared_dict():
    new_data = {"lengthInches": "8.5", "remarks": "A water pot."}

    merge_field_provenance(new_data, _saver())

    provenance = _stored_provenance(new_data)
    assert provenance["lengthInches"] is not provenance["remarks"]
    assert "method" not in provenance["remarks"]


def test_an_untouched_dimension_keeps_the_method_it_was_saved_with():
    previous = _Row(
        lengthInches="8.50",
        remarks="Old.",
        extraMetadata={"fieldProvenance": {"lengthInches": _machine_stamp()}},
    )
    new_data = {
        "lengthInches": "8.5",
        "remarks": "A water pot.",
        MARKER_BODY_KEY: {"lengthInches": {"method": "TYPED"}},
    }

    merge_field_provenance(new_data, _saver(), previous=previous)

    stamp = _stored_provenance(new_data)["lengthInches"]
    assert stamp["method"] == "VISION_MODEL"
    assert stamp["methodModelId"] == MODEL_ID
    assert _stored_provenance(new_data)["remarks"]["byName"] == "R. Menon"


def test_overtyping_a_machine_number_makes_it_the_persons_own():
    previous = _Row(
        lengthInches="8.50", extraMetadata={"fieldProvenance": {"lengthInches": _machine_stamp()}}
    )
    new_data = {"lengthInches": "9", MARKER_BODY_KEY: {"lengthInches": {"method": "TYPED"}}}

    merge_field_provenance(new_data, _saver(), previous=previous)

    stamp = _stored_provenance(new_data)["lengthInches"]
    assert stamp["method"] == "TYPED"
    for residue in ("methodProvider", "methodModelId", "methodConfidence", "methodTechnique"):
        assert residue not in stamp, f"{residue} outlived the reading it described"


def _refusal(model_cls, **body) -> str:
    import pydantic

    try:
        model_cls(**body)
    except pydantic.ValidationError as error:
        return "; ".join(e["msg"].removeprefix("Value error, ") for e in error.errors())
    raise AssertionError(f"{model_cls.__name__} accepted a marker it must refuse: {body!r}")


def test_a_method_naming_a_column_that_is_not_a_documented_dimension_is_refused_by_name():
    from app.schemas.records import ProductUpdate, ToolUpdate

    sentence = _refusal(
        ToolUpdate,
        height="6",
        lengthInches="12",
        measurementMethods={"height": {"method": "PHOTO_GEOMETRY", "technique": "SCALE"}},
    )
    assert_sentence(sentence)
    assert "height" in sentence, "a refusal that does not name the offending key cannot be acted on"
    for allowed in sorted(DIMENSION_FIELDS):
        assert allowed in sentence, f"the refusal must say {allowed} is available instead"

    sentence = _refusal(
        ProductUpdate,
        lengthInches="8.5",
        measurementMethods={"costOfMaking": {"method": "TYPED"}},
    )
    assert_sentence(sentence)
    assert "costOfMaking" in sentence


def test_a_method_this_server_does_not_know_is_refused_and_a_lower_case_typed_is_not_typed():
    from app.schemas.records import ProductUpdate

    for unknown in ("typed", "PHOTO", "GUESS", ""):
        sentence = _refusal(
            ProductUpdate,
            lengthInches="8.5",
            measurementMethods={"lengthInches": {"method": unknown}},
        )
        assert_sentence(sentence)
        assert f"{MARKER_BODY_KEY}.lengthInches" in sentence
        assert repr(unknown) in sentence, "the refusal must quote back what was actually sent"
        for known in sorted(m.value for m in MeasurementMethod):
            assert known in sentence, f"the vocabulary must be offered: {known}"

    for not_a_string in (7, True, None, ["TYPED"]):
        assert_sentence(
            _refusal(
                ProductUpdate,
                lengthInches="8.5",
                measurementMethods={"lengthInches": {"method": not_a_string}},
            )
        )


def test_a_method_for_a_dimension_this_request_is_not_sending_is_refused():
    from app.schemas.records import ToolUpdate

    omitted = _refusal(
        ToolUpdate,
        lengthInches="12",
        measurementMethods={"heightInches": {"method": "PHOTO_GEOMETRY", "technique": "SCALE"}},
    )
    assert_sentence(omitted)
    assert "heightInches" in omitted
    assert "same request" in omitted, "the refusal must say what would make it acceptable"

    cleared = _refusal(
        ToolUpdate,
        heightInches=None,
        measurementMethods={"heightInches": {"method": "TYPED"}},
    )
    assert cleared == omitted, (
        "clearing a dimension and never sending it are the same absence, and a client that gets two "
        "different sentences for them will read the difference as meaningful"
    )

    ToolUpdate(
        heightInches="7",
        measurementMethods={"heightInches": {"method": "PHOTO_GEOMETRY", "technique": "SCALE"}},
    )


def test_a_confidence_the_scale_does_not_have_is_refused_but_an_absent_one_is_not():
    from app.schemas.records import ProductUpdate

    for unreadable in (7, -0.5, "high", True, float("nan"), float("inf"), [0.8]):
        sentence = _refusal(
            ProductUpdate,
            lengthInches="8.5",
            measurementMethods={
                "lengthInches": {"method": "VISION_MODEL", MARKER_CONFIDENCE_KEY: unreadable}
            },
        )
        assert_sentence(sentence)
        assert MARKER_CONFIDENCE_KEY in sentence
        assert "0 to 1" in sentence, "the refusal must state the scale it wanted"

    ProductUpdate(
        lengthInches="8.5",
        measurementMethods={"lengthInches": {"method": "VISION_MODEL", MARKER_CONFIDENCE_KEY: None}},
    )
    ProductUpdate(
        lengthInches="8.5",
        measurementMethods={
            "lengthInches": {"method": "VISION_MODEL", MARKER_CONFIDENCE_KEY: "0.8"}
        },
    )


def test_the_create_route_chain_carries_the_marker_from_the_body_to_the_stamp():
    from app.schemas.records import ProductCreate
    from app.services.records import clean_data, decimal_to_string

    def _chain(**body):
        payload = ProductCreate(
            craftName="Pottery",
            place="Bhuj",
            artisanName="A",
            productName="Pot",
            location=_LOCATION,
            **body,
        )
        return decimal_to_string(clean_data(payload.model_dump()))

    used = _chain(lengthInches="8.5", measurementMethods={"lengthInches": _machine_marker()})
    assert used[MARKER_BODY_KEY] == {"lengthInches": _machine_marker()}, (
        "the marker must reach the merge unaltered — decimal_to_string walks inside it"
    )
    merge_field_provenance(used, _saver())
    assert MARKER_BODY_KEY not in used
    stamp = _stored_provenance(used)["lengthInches"]
    assert stamp["method"] == "VISION_MODEL"
    assert stamp["methodConfidence"] == 0.8
    assert stamp["byName"] == "R. Menon"

    unused = _chain(lengthInches="8.5")
    assert MARKER_BODY_KEY not in unused, (
        "a create that never mentions the marker must not carry it into the Prisma data dict as a "
        "null; clean_data is what removes it, and a client that has never heard of this feature is "
        "every save in the installed fleet"
    )
    merge_field_provenance(unused, _saver())
    assert _stored_provenance(unused)["lengthInches"]["method"] == UNRECORDED

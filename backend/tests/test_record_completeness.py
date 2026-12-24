from __future__ import annotations

import asyncio
import itertools
import json
import os
import pathlib
import random
import sys
from collections.abc import Callable
from types import SimpleNamespace
from typing import Any

import httpx
import pytest
from fastapi import FastAPI

import app.core.db as core_db
from app.api.router import api_router
from app.core import deps
from app.services import completeness as rc

ROOT = pathlib.Path(__file__).resolve().parents[2]
SHARED = ROOT / "shared" / "record-completeness.json"
def _text(path: pathlib.Path) -> str:
    return path.read_text(encoding="utf-8").replace("\r\n", "\n")


def test_the_shared_vectors_pass_through_evaluate_and_sentence():
    vectors = rc.RULES["vectors"]
    assert vectors, "a vector table that failed to load would pass vacuously"
    for vector in vectors:
        block = rc.evaluate(vector["kind"], vector["record"], vector["counts"])
        expect = vector["expect"]
        assert block["filled"] == expect["filled"]
        assert block["total"] == expect["total"]
        assert [item["key"] for item in block["missing"]] == expect["missing"]
        assert block["requiredMissing"] == expect["requiredMissing"]
        assert rc.sentence(block) == expect["sentence"]


def test_the_block_carries_names_never_values():
    secret = "SECRET-VALUE-9012"
    record = {"aadhaarNumber": secret, "phone": secret, "dos": secret, "craftId": secret}
    block = rc.evaluate("artisan", record, {})
    assert secret not in json.dumps(block)
    for item in block["missing"]:
        assert set(item) == {"key", "label", "words", "level"}


def _cmp_value(value: Any) -> Any:
    return getattr(value, "value", value)


def matches(row: dict[str, Any], where: dict[str, Any] | list[Any]) -> bool:
    if isinstance(where, list):
        return all(matches(row, part) for part in where)
    for key, cond in where.items():
        if key == "AND":
            parts = cond if isinstance(cond, list) else [cond]
            if not all(matches(row, part) for part in parts):
                return False
        elif key == "OR":
            if not any(matches(row, part) for part in cond):
                return False
        elif key == "NOT":
            parts = cond if isinstance(cond, list) else [cond]
            if any(matches(row, part) for part in parts):
                return False
        elif isinstance(cond, dict) and ({"none", "some", "every"} & set(cond)):
            children = row.get(key) or []
            if "none" in cond and any(matches(child, cond["none"]) for child in children):
                return False
            if "some" in cond and not any(matches(child, cond["some"]) for child in children):
                return False
        elif cond is None:
            if row.get(key) is not None:
                return False
        elif isinstance(cond, dict):
            value = _cmp_value(row.get(key))
            for op, arg in cond.items():
                if value is None:
                    return False
                if op == "in" and value not in arg:
                    return False
                if op == "not" and value == arg:
                    return False
                if op == "equals" and value != arg:
                    return False
        else:
            value = _cmp_value(row.get(key))
            if value is None or value != cond:
                return False
    return True


def counts_of(kind: str, row: dict[str, Any]) -> dict[str, int]:
    media = row.get("media") or []
    live = [m for m in media if m.get("status") != "REJECTED"]
    counts = {"photos": sum(1 for m in live if m.get("mediaType") == "IMAGE")}
    if kind == "interview":
        counts["recordings"] = sum(1 for m in live if m.get("mediaType") in ("AUDIO", "VIDEO"))
        counts["artisans"] = len(row.get("artisans") or [])
        counts["answers"] = len(row.get("responses") or [])
    if kind == "workshop":
        counts["artisans"] = max(len(row.get("artisans") or []), len(row.get("artisansLinked") or []))
        counts["crafts"] = max(len(row.get("crafts") or []), len(row.get("craftsLinked") or []))
    return counts


MEDIA_VARIANTS = [
    [],
    [{"mediaType": "IMAGE", "status": "REJECTED"}],
    [{"mediaType": "IMAGE", "status": "PENDING"}],
    [{"mediaType": "AUDIO", "status": "APPROVED"}],
    [{"mediaType": "VIDEO", "status": "REJECTED"}, {"mediaType": "VIDEO", "status": "DRAFT"}],
    [{"mediaType": "PDF", "status": "APPROVED"}],
]


def _variants(kind: str, rule: dict[str, Any]) -> list[dict[str, Any]]:
    check = rule["check"]
    if check == "present":
        path = rule["path"]
        if (kind, path) in rc.STRING_COLUMNS:
            return [{path: None}, {path: ""}, {path: "x"}]
        return [{path: None}, {path: "2026-01-01"}, {path: 0}]
    if check == "notIn":
        return [{rule["path"]: value} for value in rule["empty"]] + [{rule["path"]: "OTHER"}]
    if check == "anyPresent":
        out = [dict.fromkeys(rule["paths"])]
        for p in rule["paths"]:
            out.append({**dict.fromkeys(rule["paths"]), p: 1.5})
        return out
    of = rule["of"]
    if of in ("photos", "recordings"):
        return [{"media": v} for v in MEDIA_VARIANTS]
    if kind == "workshop" and of in ("artisans", "crafts"):
        linked = f"{of}Linked"
        return [{of: a, linked: b} for a, b in itertools.product([[], [{}]], [[], [{}]])]
    relation = "responses" if of == "answers" else of
    return [{relation: []}, {relation: [{}]}]


def _rows(kind: str, n: int = 600) -> list[dict[str, Any]]:
    rng = random.Random(f"completeness-{kind}")
    choices = [_variants(kind, rule) for rule in rc.rules_for(kind)]
    rows = []
    for _ in range(n):
        row: dict[str, Any] = {"id": f"r{len(rows)}"}
        for options in choices:
            pick = rng.choice(options)
            for key, value in pick.items():
                if key == "media" and "media" in row:
                    row["media"] = row["media"] + value
                else:
                    row[key] = value
        rows.append(row)
    rows.append({"id": "empty"})
    full: dict[str, Any] = {"id": "full"}
    for options in choices:
        full.update(options[-1])
    full["media"] = [{"mediaType": "IMAGE", "status": "APPROVED"}, {"mediaType": "AUDIO", "status": "APPROVED"}]
    rows.append(full)
    return rows


@pytest.mark.parametrize(
    ("kind", "mode"), [("artisan", "required"), ("product", "incomplete"), ("workshop", "complete")]
)
def test_the_filter_agrees_with_the_meter_row_for_row(kind, mode):
    clause = rc.missing_where(kind, mode)
    seen = set()
    for row in _rows(kind):
        block = rc.evaluate(kind, row, counts_of(kind, row))
        expected = {
            "incomplete": bool(block["missing"]),
            "required": block["requiredMissing"] > 0,
            "complete": not block["missing"],
        }[mode]
        assert matches(row, clause) == expected, (kind, mode, row, block)
        seen.add(expected)
    if mode != "required" or any(r["level"] == "required" for r in rc.rules_for(kind)):
        assert seen == {True, False}, "the generated rows never exercised both answers"


def test_an_unknown_mode_is_refused():
    with pytest.raises(ValueError):
        rc.missing_where("artisan", "nearly")
    from fastapi import HTTPException

    with pytest.raises(HTTPException) as caught:
        rc.parse_mode("nearly")
    assert caught.value.status_code == 422
    assert rc.parse_mode(None) is None and rc.parse_mode("") is None


class _Grouping:
    def __init__(self, rows: list[dict[str, Any]], calls: list[Any]) -> None:
        self.rows = rows
        self.calls = calls

    async def group_by(self, by: list[str], where: dict[str, Any], count: bool = False) -> list[dict]:
        self.calls.append((by, where))
        key = by[0]
        tally: dict[str, int] = {}
        for row in self.rows:
            if row.get(key) is not None and matches(row, where):
                tally[row[key]] = tally.get(row[key], 0) + 1
        return [{key: k, "_count": {"_all": v}} for k, v in tally.items()]


def _fake_db(monkeypatch: pytest.MonkeyPatch, **delegates: Any) -> SimpleNamespace:
    fake = SimpleNamespace(**delegates)
    real = core_db.db
    monkeypatch.setattr(core_db, "db", fake)
    for module in list(sys.modules.values()):
        if getattr(module, "__name__", "").startswith("app.") and getattr(module, "db", None) is real:
            monkeypatch.setattr(module, "db", fake)
    return fake


def test_attach_reads_through_the_routes_client_and_never_fails_the_answer():
    calls: list[Any] = []
    item = {"id": "a1", "craftId": "c1"}
    asyncio.run(rc.attach("artisan", item, client=SimpleNamespace(mediafile=_Grouping([], calls))))
    assert calls and item["completeness"]["total"] == 7

    class _Down:
        async def group_by(self, **_: Any) -> Any:
            raise RuntimeError("engine gone")

    written = {"id": "a2", "craftId": "c1"}
    assert asyncio.run(rc.attach("artisan", written, client=SimpleNamespace(mediafile=_Down()))) is written
    assert "completeness" not in written


def _sibling() -> pathlib.Path | None:
    other = "documentation-portal" if any(ROOT.glob("android/app/src/main/java/com/designprototype")) else "designer-portal"
    short = "doc" if other == "documentation-portal" else "dp"
    candidates = [
        os.environ.get("SIBLING_REPO"),
        ROOT.parent / other,
        pathlib.Path("C:/dev/IIT") / other,
        pathlib.Path("C:/dev/IIT/wt") / f"{short}-f-complete",
    ]
    for candidate in candidates:
        if candidate and (pathlib.Path(candidate) / "shared" / "record-completeness.json").is_file():
            return pathlib.Path(candidate)
    return None


def test_the_sibling_portal_carries_the_same_rules():
    sibling = _sibling()
    if sibling is None:
        pytest.skip("no sibling checkout carrying the rules (CI has one repository)")
    assert _text(sibling / "shared" / "record-completeness.json") == _text(SHARED)


_CURRENT: dict[str, Any] = {"user": None}


def _build_app() -> FastAPI:
    application = FastAPI()
    application.include_router(api_router)
    application.dependency_overrides[deps.get_current_user] = lambda: _CURRENT["user"]
    return application


_APP = _build_app()


def _call(method: str, url: str, **kwargs: Any) -> httpx.Response:
    async def run() -> httpx.Response:
        transport = httpx.ASGITransport(app=_APP)
        async with httpx.AsyncClient(transport=transport, base_url="http://complete.test") as client:
            return await client.request(method, url, **kwargs)

    return asyncio.run(run())


class _Table:
    def __init__(self, rows: list[dict[str, Any]] | None = None, relations: Callable[[dict], dict] | None = None):
        self.rows = rows or []
        self.relations = relations or (lambda row: {})
        self.wheres: list[dict] = []

    def _view(self, row: dict[str, Any]) -> dict[str, Any]:
        return {**row, **self.relations(row)}

    def _filter(self, where: dict | None) -> list[dict[str, Any]]:
        self.wheres.append(where or {})
        return [row for row in self.rows if matches(self._view(row), where or {})]

    async def count(self, where: dict | None = None) -> int:
        return len(self._filter(where))

    async def find_many(self, where: dict | None = None, skip: int = 0, take: int | None = None, **_: Any) -> list:
        found = self._filter(where)[skip:]
        return [SimpleNamespace(**row) for row in (found[:take] if take else found)]

    async def find_unique(self, where: dict, **_: Any) -> Any:
        found = self._filter(where)
        return SimpleNamespace(**found[0]) if found else None

    async def find_first(self, where: dict | None = None, **_: Any) -> Any:
        found = self._filter(where)
        return SimpleNamespace(**found[0]) if found else None

    async def create(self, data: dict, **_: Any) -> Any:
        row = {"id": f"new{len(self.rows)}", **ARTISAN_DEFAULTS, **data}
        self.rows.append(row)
        return SimpleNamespace(**row)

    async def update(self, where: dict, data: dict, **_: Any) -> Any:
        row = self._filter(where)[0]
        row.update(data)
        return SimpleNamespace(**row)

    async def group_by(self, by: list[str], where: dict, count: bool = False) -> list[dict]:
        key = by[0]
        tally: dict[str, int] = {}
        for row in self.rows:
            if row.get(key) is not None and matches(row, where):
                tally[row[key]] = tally.get(row[key], 0) + 1
        return [{key: k, "_count": {"_all": v}} for k, v in tally.items()]


AADHAAR = "234567890124"
ARTISAN_DEFAULTS = {
    "name": "Kalu Ram", "localName": None, "gender": "Male", "phone": "9876543210", "email": None,
    "place": "Bagru", "aadhaarNumber": None, "pehchanCardAvailable": False, "pehchanCardNumber": None,
    "address": None, "notes": None, "dateOfBirth": None, "craftStartDate": None, "experienceYears": None,
    "experienceMonths": None, "dos": None, "donts": None, "status": "APPROVED", "extraMetadata": {},
    "craftId": None, "locationId": None, "createdById": "owner", "workshopId": None, "createdAt": None,
    "updatedAt": None,
}


@pytest.fixture
def artisans(monkeypatch: pytest.MonkeyPatch):
    media = _Table([
        {"id": "m1", "artisanId": "complete", "mediaType": "IMAGE", "status": "APPROVED"},
        {"id": "m2", "artisanId": "rejected", "mediaType": "IMAGE", "status": "REJECTED"},
    ])
    done = {"dateOfBirth": "1971-03-04T00:00:00", "craftStartDate": "1994-06-01T00:00:00", "craftId": "c1",
            "dos": "Greet first", "donts": "No flash", "locationId": "l1"}
    rows = [
        {**ARTISAN_DEFAULTS, "id": "complete", **done, "aadhaarNumber": AADHAAR},
        {**ARTISAN_DEFAULTS, "id": "nodate", **done, "craftStartDate": None},
        {**ARTISAN_DEFAULTS, "id": "rejected", **done},
    ]
    table = _Table(rows, lambda row: {"media": [m for m in media.rows if m["artisanId"] == row["id"]]})
    grant = SimpleNamespace(status="GRANTED", tier="EDIT", allData=True, scopeItems=[])

    async def find_grant(**_: Any) -> Any:
        return grant

    _fake_db(
        monkeypatch,
        artisan=table,
        mediafile=media,
        craft=_Table([{"id": "c1", "name": "Ajrakh", "status": "ACTIVE"}]),
        location=_Table(),
        user=_Table(),
        workshop=_Table(),
        workshopartisan=_Table(),
        recordrevision=_Table(),
        dataaccessgrant=SimpleNamespace(find_unique=find_grant),
    )
    _CURRENT["user"] = SimpleNamespace(
        id="owner", email="owner@example.test", name="Owner", role="ADMIN",
        canDownloadDataset=True, canReview=True,
    )
    yield table
    _CURRENT["user"] = None


def _by_id(response: httpx.Response) -> dict[str, dict]:
    assert response.status_code == 200, response.text
    return {item["id"]: item for item in response.json()["items"]}


def test_a_masked_viewer_gets_the_same_block_and_no_values(artisans):
    as_admin = _by_id(_call("GET", "/api/artisans"))
    _CURRENT["user"] = SimpleNamespace(
        id="someone", email="r@example.test", name="R", role="RESEARCHER", canDownloadDataset=False,
        canReview=False,
    )
    as_researcher = _by_id(_call("GET", "/api/artisans"))
    assert as_researcher["complete"]["aadhaarNumber"] != AADHAAR
    for record_id in as_admin:
        assert as_admin[record_id]["completeness"] == as_researcher[record_id]["completeness"]
        assert AADHAAR not in json.dumps(as_admin[record_id]["completeness"])


def test_the_rules_endpoint_requires_sign_in():
    signed_out = FastAPI()
    signed_out.include_router(api_router)

    async def run() -> httpx.Response:
        transport = httpx.ASGITransport(app=signed_out)
        async with httpx.AsyncClient(transport=transport, base_url="http://complete.test") as client:
            return await client.get("/api/records/completeness-rules")

    assert asyncio.run(run()).status_code in (401, 403)


DB_URL = os.environ.get("RECORD_COMPLETENESS_DATABASE_URL")


@pytest.mark.skipif(not DB_URL, reason="set RECORD_COMPLETENESS_DATABASE_URL to a throwaway database")
def test_the_clauses_run_on_postgres():
    from prisma import Prisma

    async def run() -> None:
        client = Prisma(datasource={"url": DB_URL})
        await client.connect()
        try:
            delegates = {
                "artisan": client.artisan,
                "product": client.productdocumentation,
                "tool": client.tooldocumentation,
                "workshop": client.workshop,
                "interview": client.questionnaireinterview,
            }
            for kind, delegate in delegates.items():
                total = await delegate.count()
                split = []
                for mode in rc.MODES:
                    split.append(await delegate.count(where={"AND": [rc.missing_where(kind, mode)]}))
                incomplete, _required, complete = split
                assert incomplete + complete == total, kind
            for kind in rc.KINDS:
                await rc.counts_for(kind, ["nothing-here"], client=client)
        finally:
            await client.disconnect()

    asyncio.run(run())

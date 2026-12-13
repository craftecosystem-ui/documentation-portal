import asyncio
import re
from pathlib import Path
from types import SimpleNamespace
from typing import Any

import pytest
from fastapi import HTTPException
from pydantic import ValidationError

from app.schemas.records import ToolCreate, ToolUpdate

BACKEND = Path(__file__).resolve().parents[1]


class _Row:
    def __init__(self, **columns):
        self.__dict__.update(columns)

    def __getattr__(self, name):
        return None


class _Delegate:
    def __init__(self, rows: list[Any] | None = None, created: Any = None):
        self.rows = rows or []
        self.created_row = created
        self.creates: list[Any] = []
        self.inserted: list[list[dict[str, Any]]] = []
        self.deletes: list[dict[str, Any]] = []
        self.updates: list[tuple[Any, Any]] = []
        self.count_value = 0
        self.counted: list[dict[str, Any]] = []

    async def find_unique(self, where, **_kwargs):
        return next((row for row in self.rows if row.id == where.get("id")), None)

    async def find_many(self, where=None, **_kwargs):
        rows = list(self.rows)
        tool_id = (where or {}).get("toolId")
        if tool_id is not None:
            rows = [row for row in rows if row.toolId == tool_id]
        wanted = ((where or {}).get("id") or {}).get("in")
        if wanted is None:
            return rows
        return [row for row in rows if row.id in wanted]

    async def create(self, data, **_kwargs):
        self.creates.append(data)
        return self.created_row if self.created_row is not None else _Row(id="tol_new", **data)

    async def update(self, where, data, **_kwargs):
        self.updates.append((where, data))
        return _Row(id=where["id"], **data)

    async def create_many(self, data, **_kwargs):
        self.inserted.append(list(data))

    async def delete_many(self, where=None, **_kwargs):
        self.deletes.append(where or {})

    async def count(self, where=None, **_kwargs):
        self.counted.append(where or {})
        return self.count_value


class _Client(SimpleNamespace):
    pass


class _Payload(SimpleNamespace):
    def model_dump(self, **kwargs):
        excluded = kwargs.get("exclude") or set()
        if kwargs.get("exclude_unset"):
            return {k: v for k, v in self.__dict__.items() if k not in excluded}
        return {k: v for k, v in self.__dict__.items() if k not in excluded}


def _user(user_id: str = "usr_7"):
    return _Row(id=user_id, name="R. Menon", role="RESEARCHER")


async def _identity(data):
    return data


async def _no_workshop_check(_user, _workshop_id):
    return None


async def _no_relations(_rows, _relations):
    return None


async def _no_status_policy(_user, _record, _data):
    return None


def _crafts() -> _Delegate:
    return _Delegate(
        rows=[
            _Row(id="crf_bandhani", name="Bandhani", createdById="usr_9"),
            _Row(id="crf_block", name="Block Printing", createdById="usr_9"),
            _Row(id="crf_zardozi", name="Zardozi", createdById="usr_9"),
        ]
    )


def _artisans() -> _Delegate:
    return _Delegate(
        rows=[
            _Row(id="art_1", name="A. Khatri", place="Bhuj", createdById="usr_7"),
            _Row(id="art_2", name="B. Khatri", place="Bhuj", createdById="usr_7"),
            _Row(id="art_stranger", name="C. Rao", place="Bagru", createdById="usr_99"),
        ]
    )


def _create_payload(**overrides) -> _Payload:
    fields = {
        "craftName": "Bandhani",
        "place": "Bhuj",
        "artisanName": "A. Khatri",
        "toolkitName": "Dyeing Vat",
        "craftId": None,
        "artisanId": None,
        "craftIds": None,
        "artisanIds": None,
        "workshopId": None,
        "clientKey": None,
        "location": None,
        "extraMetadata": None,
        "status": "PENDING",
    }
    fields.update(overrides)
    return _Payload(**fields)


def _drive_create(monkeypatch, payload: _Payload, *, user=None, tools_db=None):
    from app.api.routes import tools

    client = tools_db or _Client(
        tooldocumentation=_Delegate(),
        craft=_crafts(),
        artisan=_artisans(),
        toolcraft=_Delegate(),
        toolartisan=_Delegate(),
    )
    monkeypatch.setattr(tools, "db", client)
    monkeypatch.setattr(tools, "attach_location", _identity)
    monkeypatch.setattr(tools, "enforce_workshop_submission", _no_workshop_check)
    monkeypatch.setattr(tools, "hydrate_relations", _no_relations)
    monkeypatch.setattr(tools, "public_encode", lambda row, *_a, **_kw: dict(vars(row)))

    answer = asyncio.run(tools.create_tool(payload, user or _user()))
    return client, answer


def _link_rows(prefix: str, column: str, ids, tool_id: str = "tol_1") -> list[_Row]:
    return [
        _Row(
            id=f"{prefix}_{index}",
            toolId=tool_id,
            createdAt=f"2026-01-0{index + 1}T00:00:00",
            **{column: value},
        )
        for index, value in enumerate(ids)
    ]


def _drive_update(
    monkeypatch,
    fields: dict[str, Any],
    stored: _Row,
    *,
    privileged=True,
    user=None,
    stored_crafts=(),
    stored_artisans=(),
    guard=None,
):
    from app.api.routes import tools

    client = _Client(
        tooldocumentation=_Delegate(),
        craft=_crafts(),
        artisan=_artisans(),
        toolcraft=_Delegate(rows=_link_rows("tcr", "craftId", stored_crafts)),
        toolartisan=_Delegate(rows=_link_rows("tar", "artisanId", stored_artisans)),
    )

    async def _require_record(_delegate, _record_id):
        return stored

    async def _privilege(_record, _user, _kind):
        return privileged

    async def _guard(_record, _user, _data, _kind, **_kwargs):
        return privileged

    monkeypatch.setattr(tools, "db", client)
    monkeypatch.setattr(tools, "require_record", _require_record)
    monkeypatch.setattr(tools, "record_edit_privilege", _privilege)
    monkeypatch.setattr(tools, "guard_record_edit", guard or _guard)
    monkeypatch.setattr(tools, "apply_status_policy_update", _no_status_policy)
    monkeypatch.setattr(tools, "attach_location", _identity)
    monkeypatch.setattr(tools, "enforce_workshop_submission", _no_workshop_check)
    monkeypatch.setattr(tools, "hydrate_relations", _no_relations)
    monkeypatch.setattr(tools, "public_encode", lambda row, *_a, **_kw: dict(vars(row)))

    answer = asyncio.run(tools.update_tool("tol_1", _Payload(**fields), user or _user()))
    return client, answer


def test_an_explicit_null_link_list_is_refused_by_name():
    body = {
        "craftName": "Bandhani",
        "place": "Bhuj",
        "artisanName": "A. Khatri",
        "toolkitName": "Dyeing vat",
        "location": {"latitude": 23.24, "longitude": 69.66, "state": "Gujarat", "district": "Kachchh"},
    }
    for key in ("craftIds", "artisanIds"):
        with pytest.raises(ValidationError) as refusal:
            ToolCreate(**body, **{key: None})
        assert key in {str(error["loc"][0]) for error in refusal.value.errors()}
        assert "send []" in str(refusal.value)

        with pytest.raises(ValidationError):
            ToolUpdate(**{key: None})


def test_a_create_writes_one_link_row_per_craft_and_derives_both_columns(monkeypatch):
    client, answer = _drive_create(
        monkeypatch,
        _create_payload(craftIds=["crf_block", "crf_bandhani"], craftName="Whatever The Box Said"),
    )

    written = client.tooldocumentation.creates[0]
    assert written["craftId"] == "crf_block"
    assert written["craftName"] == "Block Printing, Bandhani"
    assert "craftIds" not in written, (
        "`craftIds` reached `db.tooldocumentation.create(data=...)`. It is not a column, so this is a "
        "500 on the save rather than anything a researcher could act on."
    )
    assert client.toolcraft.inserted == [
        [
            {"toolId": "tol_new", "craftId": "crf_block"},
            {"toolId": "tol_new", "craftId": "crf_bandhani"},
        ]
    ]
    assert answer["craftName"] == "Block Printing, Bandhani"


def test_an_unknown_craft_is_a_404_before_a_single_row_is_written(monkeypatch):
    from app.api.routes import tools

    client = _Client(
        tooldocumentation=_Delegate(),
        craft=_crafts(),
        artisan=_artisans(),
        toolcraft=_Delegate(),
        toolartisan=_Delegate(),
    )
    monkeypatch.setattr(tools, "db", client)
    monkeypatch.setattr(tools, "attach_location", _identity)
    monkeypatch.setattr(tools, "enforce_workshop_submission", _no_workshop_check)
    monkeypatch.setattr(tools, "hydrate_relations", _no_relations)
    monkeypatch.setattr(tools, "public_encode", lambda row, *_a, **_kw: dict(vars(row)))

    with pytest.raises(HTTPException) as refusal:
        asyncio.run(
            tools.create_tool(
                _create_payload(craftIds=["crf_bandhani", "crf_gone"]), _user()
            )
        )

    assert refusal.value.status_code == 404
    assert refusal.value.detail == "Record not found"
    assert client.tooldocumentation.creates == [], (
        "the tool row was written before the ids were checked"
    )
    assert client.toolcraft.inserted == []


def _stored_tool(**overrides) -> _Row:
    fields = {
        "id": "tol_1",
        "createdById": "usr_7",
        "status": "PENDING",
        "workshopId": None,
        "extraMetadata": {},
        "craftId": "crf_bandhani",
        "craftName": "Bandhani",
        "artisanId": "art_1",
        "artisanName": "A. Khatri",
        "place": "Bhuj",
    }
    fields.update(overrides)
    return _Row(**fields)


def test_a_patch_replaces_the_whole_link_set_rather_than_diffing_it(monkeypatch):
    client, _ = _drive_update(
        monkeypatch,
        {"craftIds": ["crf_zardozi", "crf_block"]},
        _stored_tool(),
    )

    assert client.toolcraft.deletes == [{"toolId": "tol_1"}]
    assert client.toolcraft.inserted == [
        [
            {"toolId": "tol_1", "craftId": "crf_zardozi"},
            {"toolId": "tol_1", "craftId": "crf_block"},
        ]
    ]
    written = client.tooldocumentation.updates[0][1]
    assert written["craftId"] == "crf_zardozi"
    assert written["craftName"] == "Zardozi, Block Printing"


def test_an_empty_list_on_a_patch_deletes_every_link_and_leaves_the_columns_alone(monkeypatch):
    client, _ = _drive_update(
        monkeypatch,
        {"craftIds": [], "artisanIds": []},
        _stored_tool(),
        stored_crafts=["crf_bandhani"],
        stored_artisans=["art_1"],
    )

    assert client.toolcraft.deletes == [{"toolId": "tol_1"}]
    assert client.toolcraft.inserted == []
    assert client.toolartisan.deletes == [{"toolId": "tol_1"}]
    assert client.toolartisan.inserted == []
    written = client.tooldocumentation.updates[0][1]
    assert "craftName" not in written
    assert "craftId" not in written
    assert "artisanName" not in written

    already_empty, _ = _drive_update(monkeypatch, {"craftIds": [], "artisanIds": []}, _stored_tool())
    assert already_empty.toolcraft.deletes == []
    assert already_empty.toolartisan.deletes == []


def test_an_absent_list_on_a_patch_leaves_the_stored_links_untouched(monkeypatch):
    client, _ = _drive_update(monkeypatch, {"remarks": "Rehandled in 2019"}, _stored_tool())

    assert client.toolcraft.deletes == []
    assert client.toolcraft.inserted == []
    assert client.toolartisan.deletes == []


def test_an_unknown_craft_on_a_patch_is_refused_above_the_edit_ledger(monkeypatch):
    from app.api.routes import tools

    guarded: list[str] = []

    async def _guard(_record, _user, _data, _kind, **_kwargs):
        guarded.append("ran")
        return True

    client = _Client(
        tooldocumentation=_Delegate(),
        craft=_crafts(),
        artisan=_artisans(),
        toolcraft=_Delegate(),
        toolartisan=_Delegate(),
    )

    async def _require_record(_delegate, _record_id):
        return _stored_tool()

    monkeypatch.setattr(tools, "db", client)
    monkeypatch.setattr(tools, "require_record", _require_record)
    monkeypatch.setattr(tools, "guard_record_edit", _guard)
    monkeypatch.setattr(tools, "apply_status_policy_update", _no_status_policy)
    monkeypatch.setattr(tools, "attach_location", _identity)
    monkeypatch.setattr(tools, "enforce_workshop_submission", _no_workshop_check)
    monkeypatch.setattr(tools, "hydrate_relations", _no_relations)
    monkeypatch.setattr(tools, "public_encode", lambda row, *_a, **_kw: dict(vars(row)))

    with pytest.raises(HTTPException) as refusal:
        asyncio.run(tools.update_tool("tol_1", _Payload(craftIds=["crf_gone"]), _user()))

    assert refusal.value.status_code == 404
    assert guarded == [], "the edit ledger was written before the craft ids were checked"
    assert client.tooldocumentation.updates == []


def test_linking_a_strangers_artisan_is_refused_for_a_caller_with_no_standing(monkeypatch):
    from app.api.routes import tools
    from app.services import access

    monkeypatch.setattr(access, "effective_tier_for_record", _no_tier)

    with pytest.raises(HTTPException) as refusal:
        _drive_update(
            monkeypatch,
            {"artisanIds": ["art_stranger"]},
            _stored_tool(createdById="usr_99"),
            user=_user("usr_7"),
            privileged=False,
        )

    assert refusal.value.status_code == 403
    assert refusal.value.detail == tools._FOREIGN_ARTISAN_REFUSAL
    assert "you may only assign it to your own artisans" in refusal.value.detail


async def _no_tier(_user, _owner_id, _record_type, _record_id):
    return "VIEW"


def test_an_ordinary_contributor_cannot_blank_a_populated_link_set(monkeypatch):
    with pytest.raises(HTTPException) as refusal:
        _drive_update(
            monkeypatch,
            {"craftIds": []},
            _stored_tool(createdById="usr_99"),
            user=_user("usr_7"),
            privileged=False,
            stored_crafts=["crf_bandhani", "crf_block"],
        )

    assert refusal.value.status_code == 403
    assert "crafts" in refusal.value.detail


def test_the_blanking_refusal_lands_before_the_row_and_the_links_are_touched(monkeypatch):
    from app.api.routes import tools

    client = _Client(
        tooldocumentation=_Delegate(),
        craft=_crafts(),
        artisan=_artisans(),
        toolcraft=_Delegate(rows=_link_rows("tcr", "craftId", ["crf_bandhani"])),
        toolartisan=_Delegate(),
    )

    async def _require_record(_delegate, _record_id):
        return _stored_tool(createdById="usr_99")

    async def _privilege(_record, _user, _kind):
        return False

    ledger: list[str] = []

    async def _guard(_record, _user, _data, _kind, **_kwargs):
        ledger.append("RecordRevision committed")
        return False

    monkeypatch.setattr(tools, "db", client)
    monkeypatch.setattr(tools, "require_record", _require_record)
    monkeypatch.setattr(tools, "record_edit_privilege", _privilege)
    monkeypatch.setattr(tools, "guard_record_edit", _guard)
    monkeypatch.setattr(tools, "apply_status_policy_update", _no_status_policy)
    monkeypatch.setattr(tools, "attach_location", _identity)
    monkeypatch.setattr(tools, "enforce_workshop_submission", _no_workshop_check)
    monkeypatch.setattr(tools, "hydrate_relations", _no_relations)
    monkeypatch.setattr(tools, "public_encode", lambda row, *_a, **_kw: dict(vars(row)))

    with pytest.raises(HTTPException):
        asyncio.run(tools.update_tool("tol_1", _Payload(craftIds=[]), _user("usr_7")))

    assert client.tooldocumentation.updates == [], (
        "the tool row was written before the relation guard ran — the contributor is told the save "
        "failed, and the columns they changed are stored anyway"
    )
    assert ledger == [], (
        "the edit ledger was written before the relation guard ran, so RecordRevision now holds a "
        "permanent claim about an edit that was refused"
    )
    assert client.toolcraft.deletes == [], "the links were deleted before the refusal"


def test_adding_a_new_foreign_artisan_is_still_refused(monkeypatch):
    from app.api.routes import tools
    from app.services import access

    monkeypatch.setattr(access, "effective_tier_for_record", _no_tier)

    with pytest.raises(HTTPException) as refusal:
        _drive_update(
            monkeypatch,
            {"artisanIds": ["art_stranger", "art_1"]},
            _stored_tool(createdById="usr_99"),
            user=_user("usr_7"),
            privileged=False,
            stored_artisans=["art_1"],
        )

    assert refusal.value.status_code == 403
    assert refusal.value.detail == tools._FOREIGN_ARTISAN_REFUSAL


def test_a_replayed_create_repairs_empty_links_and_never_touches_populated_ones(monkeypatch):
    from app.api.routes import tools

    stored = _Row(id="tol_1", createdById="usr_7", clientKey="key-1", craftName="Bandhani")
    client = _Client(
        tooldocumentation=_Delegate(rows=[stored]),
        craft=_crafts(),
        artisan=_artisans(),
        toolcraft=_Delegate(),
        toolartisan=_Delegate(),
    )

    async def _find_unique(where, **_kwargs):
        return stored if where.get("clientKey") == "key-1" else None

    client.tooldocumentation.find_unique = _find_unique

    async def _no_gate(*_args, **_kwargs):
        raise AssertionError("a create gate ran on the replay path")

    monkeypatch.setattr(tools, "db", client)
    monkeypatch.setattr(tools, "attach_location", _no_gate)
    monkeypatch.setattr(tools, "enforce_workshop_submission", _no_gate)
    monkeypatch.setattr(tools, "hydrate_relations", _no_relations)
    monkeypatch.setattr(tools, "public_encode", lambda row, *_a, **_kw: dict(vars(row)))

    payload = _create_payload(clientKey="key-1", craftIds=["crf_bandhani"])

    client.toolcraft.count_value = 0
    asyncio.run(tools.create_tool(payload, _user()))
    assert client.tooldocumentation.creates == [], "the replay wrote a SECOND tool row"
    assert client.toolcraft.inserted == [[{"toolId": "tol_1", "craftId": "crf_bandhani"}]]

    client.toolcraft.inserted.clear()
    client.toolcraft.count_value = 3
    asyncio.run(tools.create_tool(payload, _user()))
    assert client.toolcraft.inserted == []
    assert client.toolcraft.deletes == [], (
        "the repair path deleted links it was only allowed to add to"
    )


def test_a_repair_drops_an_id_whose_record_has_since_been_deleted(monkeypatch):
    from app.api.routes import tools

    client = _Client(
        craft=_crafts(), artisan=_artisans(), toolcraft=_Delegate(), toolartisan=_Delegate()
    )
    monkeypatch.setattr(tools, "db", client)

    wrote = asyncio.run(
        tools._repair_empty_links("tol_1", ["crf_gone", "crf_block"], None)
    )

    assert wrote is True
    assert client.toolcraft.inserted == [[{"toolId": "tol_1", "craftId": "crf_block"}]]


def _many_crafts(count: int, name: str) -> _Delegate:
    return _Delegate(
        rows=[_Row(id=f"crf_{i}", name=f"{name} {i}", createdById="usr_9") for i in range(count)]
    )


def test_a_join_too_long_to_store_is_refused_before_anything_is_written(monkeypatch):
    from app.api.routes import tools
    from app.schemas.records import TOOL_CRAFT_NAME_MAX

    client = _Client(
        tooldocumentation=_Delegate(),
        craft=_many_crafts(12, "X" * 176),
        artisan=_artisans(),
        toolcraft=_Delegate(),
        toolartisan=_Delegate(),
    )
    monkeypatch.setattr(tools, "db", client)
    monkeypatch.setattr(tools, "attach_location", _identity)
    monkeypatch.setattr(tools, "enforce_workshop_submission", _no_workshop_check)
    monkeypatch.setattr(tools, "hydrate_relations", _no_relations)
    monkeypatch.setattr(tools, "public_encode", lambda row, *_a, **_kw: dict(vars(row)))

    with pytest.raises(HTTPException) as refusal:
        asyncio.run(
            tools.create_tool(
                _create_payload(craftIds=[f"crf_{i}" for i in range(12)]), _user()
            )
        )

    assert refusal.value.status_code == 422
    assert "12 linked crafts" in refusal.value.detail
    assert str(TOOL_CRAFT_NAME_MAX) in refusal.value.detail
    assert client.tooldocumentation.creates == [], "the tool was written with a name it cannot keep"
    assert client.toolcraft.inserted == []


def _migration_sql(*, statements_only: bool = False) -> str:
    path = BACKEND / "prisma" / "migrations" / "20260915100000_tool_craft_links" / "migration.sql"
    assert path.exists(), "the ToolCraft migration is missing"
    sql = path.read_text(encoding="utf-8")
    if not statements_only:
        return sql
    kept = [line for line in sql.splitlines() if not line.lstrip().startswith("--")]
    return "\n".join(kept)


def test_the_migration_is_additive_and_touches_no_existing_table():
    sql = _migration_sql(statements_only=True)

    assert re.search(r'CREATE TABLE IF NOT EXISTS "ToolCraft"', sql)
    for forbidden in ("DROP TABLE", "DROP COLUMN", "ALTER COLUMN", "DROP CONSTRAINT", "DROP INDEX"):
        assert forbidden not in sql, f"{forbidden} in an additive migration"
    for statement in re.findall(r'ALTER TABLE "(\w+)"', sql):
        assert statement == "ToolCraft", f'the migration alters "{statement}", which already exists'
    assert "CONCURRENTLY" not in sql, (
        "prisma sends a migration as one multi-statement query inside an implicit transaction, so "
        "CREATE INDEX CONCURRENTLY fails with PG 25001 / P3018 and blocks every later migration — "
        "20260726200000 sets that out at length"
    )


def test_the_migration_backfills_every_tool_that_already_names_a_craft():
    sql = _migration_sql()

    assert 'INSERT INTO "ToolCraft"' in sql
    assert 'FROM "ToolDocumentation" t' in sql
    assert 'WHERE t."craftId" IS NOT NULL' in sql
    assert 'ON CONFLICT ("toolId", "craftId") DO NOTHING' in sql, (
        "a re-run of a half-applied migration would mint a second row for the same pair"
    )
    assert "md5(" in sql, (
        "the backfilled ids are random rather than derived from the pair, so a re-run cannot be "
        "idempotent on an index build that had not landed"
    )
    assert 't."createdAt"' in sql, (
        "the backfill stamps CURRENT_TIMESTAMP, so every link shares one instant and 'oldest first' "
        "over the whole table is arbitrary"
    )

from __future__ import annotations

import os
import pathlib
from types import SimpleNamespace
from typing import Any

import pytest

from app.services import cross_portal_codes as cpc

pytestmark = pytest.mark.anyio

BACKEND = pathlib.Path(__file__).resolve().parents[1]
ROOT = BACKEND.parent
MIGRATION = BACKEND / "prisma" / "migrations" / "20261021090000_cross_portal_codes" / "migration.sql"
SEEDED_BY_MIGRATION = ("CTW2", "CTW3")
IS_DESIGNER_PORTAL = any(ROOT.glob("android/app/src/main/java/com/designprototype"))


@pytest.fixture(scope="module")
def anyio_backend():
    return "asyncio"


def test_the_sql_folding_matches_the_python_folding_on_everything_in_the_file():
    shared = cpc.shared()
    texts = [s for c in shared.crafts for s in (c.name, *c.spellings)] + [
        q.prompt for q in shared.questions
    ]
    disagree = [t for t in texts if cpc.normalise(t) != cpc.sql_normalise_emulation(t)]
    assert disagree == []


def _sql_literal(text: str) -> str:
    return "'" + text.replace("'", "''") + "'"


def test_the_migration_seeds_exactly_what_the_file_holds():
    sql = MIGRATION.read_text(encoding="utf-8")
    shared = cpc.shared()
    for craft in shared.crafts:
        assert f"({_sql_literal(craft.code)}, {_sql_literal(craft.name)}, CURRENT_TIMESTAMP)" in sql
        for spelling in (craft.name, *craft.spellings):
            assert f"({_sql_literal(cpc.normalise(spelling))}, " in sql, spelling
    for q in (q for q in shared.questions if q.instrument in SEEDED_BY_MIGRATION):
        row = f"({_sql_literal(q.section)}, {_sql_literal(cpc.normalise(q.prompt))}, {_sql_literal(q.code)})"
        assert row in sql, q.code
    assert cpc.SQL_ACCENTS_FROM in sql and cpc.SQL_ACCENTS_TO in sql


def test_the_migration_is_additive_and_guarded():
    sql = MIGRATION.read_text(encoding="utf-8")
    statements = [s.strip() for s in sql.split(";") if s.strip()]
    for statement in statements:
        body = "\n".join(line for line in statement.splitlines() if not line.startswith("--"))
        upper = body.upper()
        assert "DROP COLUMN" not in upper and "DELETE FROM" not in upper, body[:120]
        if upper.startswith("UPDATE"):
            assert '"questionCode" IS NULL' in body or '"craftCode" IS NULL' in body, body[:200]
        if upper.startswith("ALTER TABLE") and "ADD COLUMN" in upper:
            assert "IF NOT EXISTS" in upper
    assert ("QuestionnaireFormQuestion" in sql) == IS_DESIGNER_PORTAL


class _Table:
    def __init__(self, key: str, rows: list[dict[str, Any]] | None = None):
        self.key = key
        self.rows = [dict(r) for r in rows or []]

    def _match(self, row: dict[str, Any], where: dict[str, Any]) -> bool:
        return all(row.get(k) == v for k, v in where.items())

    async def find_unique(self, where):
        hit = next((r for r in self.rows if self._match(r, where)), None)
        return SimpleNamespace(**hit) if hit else None

    async def find_many(self, where=None, include=None, order=None):
        return [SimpleNamespace(**r) for r in self.rows if self._match(r, where or {})]

    async def create(self, data):
        self.rows.append(dict(data))
        return SimpleNamespace(**data)

    async def update(self, where, data):
        for row in self.rows:
            if self._match(row, where):
                row.update(data)
                return SimpleNamespace(**row)
        raise AssertionError(f"no row {where}")


def _client(**tables: _Table) -> SimpleNamespace:
    defaults = {
        "craftcode": _Table("code"),
        "craftspelling": _Table("spelling"),
        "craft": _Table("id"),
        "questionnairequestion": _Table("id"),
    }
    defaults.update(tables)
    return SimpleNamespace(**defaults)


async def test_mapping_never_writes_a_shared_spelling_and_refuses_an_unknown_code():
    client = _client(craft=_Table("id", [{"id": "c1", "name": "Bandhej", "craftCode": None}]))
    craft = SimpleNamespace(id="c1", name="Bandhej")
    await cpc.map_craft(client, craft=craft, code="patola", remember_spelling=True, user_id="u1")
    assert client.craftspelling.rows == []
    with pytest.raises(ValueError):
        await cpc.map_craft(client, craft=craft, code="no-such-code", remember_spelling=False, user_id=None)


async def test_reconcile_sets_clears_and_leaves_alone():
    client = _client(
        questionnairequestion=_Table(
            "id",
            [
                {"id": "q1", "sectionCode": "RESP", "prompt": "Name of Artisan", "questionCode": None},
                {"id": "q2", "sectionCode": "RESP", "prompt": "Reworded by a builder", "questionCode": "CTW2.RESP.02"},
                {"id": "q3", "sectionCode": "RESP", "prompt": "Craft", "questionCode": "CTW2.RESP.02"},
            ],
        )
    )
    assert await cpc.reconcile_question_codes(client) == 2
    codes = {r["id"]: r["questionCode"] for r in client.questionnairequestion.rows}
    assert codes == {"q1": "CTW2.RESP.01", "q2": None, "q3": "CTW2.RESP.02"}
    assert await cpc.reconcile_question_codes(client) == 0


SHARED_FILES = (
    "backend/app/data/cross_portal_codes.json",
    "backend/app/services/cross_portal_codes.py",
    "backend/app/api/routes/craft_codes.py",
    "backend/tests/test_cross_portal_codes.py",
)


def _sibling() -> pathlib.Path | None:
    other = "documentation-portal" if IS_DESIGNER_PORTAL else "designer-portal"
    worktree_twin = (
        ROOT.name.replace("dp-", "doc-", 1) if IS_DESIGNER_PORTAL else ROOT.name.replace("doc-", "dp-", 1)
    )
    candidates = [
        os.environ.get("SIBLING_REPO"),
        ROOT.parent / worktree_twin,
        ROOT.parent / other,
        pathlib.Path("C:/dev/IIT") / other,
    ]
    for candidate in candidates:
        if candidate and (pathlib.Path(candidate) / SHARED_FILES[0]).is_file():
            return pathlib.Path(candidate)
    return None


def test_the_sibling_portal_carries_the_same_codes_and_implementation():
    sibling = _sibling()
    if sibling is None:
        pytest.skip("no sibling checkout carrying the codes (CI has one repository)")
    for rel in SHARED_FILES:
        mine = (ROOT / rel).read_text(encoding="utf-8").replace("\r\n", "\n")
        theirs = (sibling / rel).read_text(encoding="utf-8").replace("\r\n", "\n")
        assert mine == theirs, f"{rel} differs from {sibling / rel}"


async def test_an_admins_mapping_is_written_to_the_audit_ledger(monkeypatch):
    from app.api.routes import craft_codes as routes

    client = _client(craft=_Table("id", [{"id": "c1", "name": "Kota Doria", "craftCode": None}]))
    monkeypatch.setattr(routes, "db", client)
    ledger: list[Any] = []

    async def record_revision(record, user, data, record_type, **_k):
        ledger.append((record.id, record.craftCode, data, record_type, user.id))

    monkeypatch.setattr(routes, "record_revision", record_revision)
    admin = SimpleNamespace(id="admin1", role="ADMIN")
    out = await routes.assign_craft_code("c1", routes.CraftCodeAssign(code="ikat"), admin)
    assert out["craftCode"] == "ikat"
    assert ledger == [("c1", None, {"craftCode": "ikat"}, "craft", "admin1")]

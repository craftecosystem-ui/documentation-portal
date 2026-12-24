import re
import sqlite3
from pathlib import Path

import pytest

BACKEND_ROOT = Path(__file__).resolve().parents[1]
MIGRATION = (
    BACKEND_ROOT
    / "prisma"
    / "migrations"
    / "20260913100000_questionnaire_instruments"
    / "migration.sql"
)

REWRITES: tuple[tuple[str, str, str], ...] = (
    (
        r"TIMESTAMP\(3\)",
        "TEXT",
        "SQLite has no parameterised timestamp type; it stores ISO strings.",
    ),
    (
        r'u\."role"::text',
        'u."role"',
        "SQLite has no `::` cast. The column is already text here, so dropping the cast changes "
        "which user the CASE picks not at all.",
    ),
    (
        r'WHERE "isDefault";',
        'WHERE "isDefault" = 1;',
        "SQLite has no boolean truthiness in an index predicate. `= 1` is the same predicate over "
        "the same storage, so the PARTIAL index this test exists to prove is still partial.",
    ),
    (
        r'ALTER TABLE "\w+"\s+(?:DROP CONSTRAINT IF EXISTS|ADD CONSTRAINT)[^;]*;',
        "",
        "SQLite cannot add or drop a foreign key after table creation. The FKs are not what this "
        "test is about — the backfill and the indexes are — and their absence changes none of it.",
    ),
    (
        r'ALTER TABLE "\w+"\s+ALTER COLUMN "\w+" SET NOT NULL;',
        "",
        "SQLite has no ALTER COLUMN. The columns are asserted to be fully populated instead, which "
        "is the property SET NOT NULL would enforce and the one that can actually fail.",
    ),
    (
        r'ALTER TABLE\s+("\w+")\s+ADD COLUMN IF NOT EXISTS',
        r"ALTER TABLE \1 ADD COLUMN",
        "SQLite has no IF NOT EXISTS on ADD COLUMN. Without this rewrite ALL FOUR step-3 statements "
        "raise and the harness never reaches an assertion. Because the rewrite removes the guard, "
        "step 3 may only run once per fresh in-memory database — which is exactly what the "
        "double-run test asserts about, catching `duplicate column name` and nothing else.",
    ),
)


def _translate(sql: str) -> str:
    for pattern, replacement, why in REWRITES:
        sql, applied = re.subn(pattern, replacement, sql)
        assert applied, (
            f"The SQLite rewrite for {pattern!r} matched nothing in the migration. Either the "
            f"migration no longer contains that construct (delete the rewrite) or it was written "
            f"differently (fix the rewrite). It exists because: {why}"
        )
    return sql


SCHEMA_BEFORE = """
CREATE TABLE "User" (
    "id" TEXT PRIMARY KEY, "email" TEXT NOT NULL UNIQUE, "name" TEXT NOT NULL,
    "role" TEXT NOT NULL, "createdAt" TEXT NOT NULL
);
CREATE TABLE "QuestionnaireSection" (
    "id" TEXT PRIMARY KEY, "code" TEXT NOT NULL, "title" TEXT NOT NULL,
    "sortOrder" INTEGER NOT NULL, "isActive" INTEGER NOT NULL DEFAULT 1,
    "createdAt" TEXT NOT NULL, "updatedAt" TEXT NOT NULL
);
CREATE UNIQUE INDEX "QuestionnaireSection_code_key" ON "QuestionnaireSection"("code");
CREATE UNIQUE INDEX "QuestionnaireSection_sortOrder_key" ON "QuestionnaireSection"("sortOrder");
CREATE INDEX "QuestionnaireSection_isActive_sortOrder_idx"
    ON "QuestionnaireSection"("isActive", "sortOrder");
CREATE INDEX "QuestionnaireSection_code_idx" ON "QuestionnaireSection"("code");
CREATE TABLE "QuestionnaireQuestion" (
    "id" TEXT PRIMARY KEY, "sectionId" TEXT, "sectionCode" TEXT NOT NULL,
    "sectionTitle" TEXT NOT NULL, "prompt" TEXT NOT NULL, "sortOrder" INTEGER NOT NULL,
    "isActive" INTEGER NOT NULL DEFAULT 1, "createdAt" TEXT NOT NULL, "updatedAt" TEXT NOT NULL
);
CREATE TABLE "QuestionnaireInterview" (
    "id" TEXT PRIMARY KEY, "title" TEXT NOT NULL, "artisanSetKey" TEXT, "workshopId" TEXT,
    "createdAt" TEXT NOT NULL, "updatedAt" TEXT NOT NULL
);
CREATE UNIQUE INDEX "QuestionnaireInterview_artisanSetKey_key"
    ON "QuestionnaireInterview"("artisanSetKey");
CREATE TABLE "Workshop" (
    "id" TEXT PRIMARY KEY, "title" TEXT NOT NULL, "createdAt" TEXT NOT NULL,
    "updatedAt" TEXT NOT NULL
);
"""

W2_CODES = ["RESP"] + [chr(ord("A") + i) for i in range(23)]


def _seed(connection: sqlite3.Connection, *, with_users: bool = True) -> None:
    if with_users:
        connection.executemany(
            'INSERT INTO "User" VALUES (?, ?, ?, ?, ?)',
            [
                ("u-old", "old@example.test", "Old researcher", "RESEARCHER", "2024-01-01"),
                ("u-admin", "admin@example.test", "An admin", "ADMIN", "2025-01-01"),
                ("u-master", "master@example.test", "The owner", "MASTER_ADMIN", "2026-01-01"),
            ],
        )
    connection.executemany(
        'INSERT INTO "QuestionnaireSection" VALUES (?, ?, ?, ?, 1, ?, ?)',
        [
            (f"sec-{code}", code, f"Section {code}", order, "2026-01-01", "2026-01-01")
            for order, code in enumerate(W2_CODES, start=1)
        ],
    )
    per_section = [12] * 20 + [11] * 4
    assert sum(per_section) == 284
    questions = []
    for code, count in zip(W2_CODES, per_section, strict=True):
        for n in range(1, count + 1):
            questions.append(
                (
                    f"q-{code}-{n}",
                    f"sec-{code}",
                    code,
                    f"Section {code}",
                    f"Prompt {code}{n} — with an em dash",
                    n,
                    "2026-01-01",
                    "2026-01-01",
                )
            )
    questions.append(
        ("q-orphan", None, "A", "Section A", "A question added through the builder", 99,
         "2026-01-01", "2026-01-01")
    )
    connection.executemany(
        'INSERT INTO "QuestionnaireQuestion" '
        '("id", "sectionId", "sectionCode", "sectionTitle", "prompt", "sortOrder", "createdAt", '
        '"updatedAt") VALUES (?, ?, ?, ?, ?, ?, ?, ?)',
        questions,
    )
    connection.executemany(
        'INSERT INTO "QuestionnaireInterview" VALUES (?, ?, ?, ?, ?, ?)',
        [
            ("iv-1", "Vikram alone", "a1", "w-1", "2026-02-01", "2026-02-01"),
            ("iv-2", "Group of three", "a1,a2,a3", "w-1", "2026-02-02", "2026-02-02"),
            ("iv-3", "No artisans named", None, None, "2026-02-03", "2026-02-03"),
        ],
    )
    connection.executemany(
        'INSERT INTO "Workshop" VALUES (?, ?, ?, ?)',
        [
            ("w-1", "2nd Craft Toolkit Workshop, Almora", "2026-01-10", "2026-01-10"),
            ("w-2", "3rd Craft Toolkit Workshop, Dehradun", "2026-09-01", "2026-09-01"),
        ],
    )


def _connect(*, with_users: bool = True) -> sqlite3.Connection:
    connection = sqlite3.connect(":memory:")
    connection.row_factory = sqlite3.Row
    connection.executescript(SCHEMA_BEFORE)
    _seed(connection, with_users=with_users)
    return connection


def _migrate(connection: sqlite3.Connection) -> None:
    connection.executescript(_translate(MIGRATION.read_text(encoding="utf-8")))


@pytest.fixture()
def migrated() -> sqlite3.Connection:
    connection = _connect()
    try:
        _migrate(connection)
        yield connection
    finally:
        connection.close()


def _index_names(connection: sqlite3.Connection) -> set[str]:
    return {
        row["name"]
        for row in connection.execute("SELECT name FROM sqlite_master WHERE type = 'index'")
        if row["name"]
    }


def test_at_most_one_questionnaire_may_be_the_default(migrated: sqlite3.Connection) -> None:
    assert "Questionnaire_isDefault_key" in _index_names(migrated)
    with pytest.raises(sqlite3.IntegrityError):
        migrated.execute(
            'INSERT INTO "Questionnaire" '
            '("id","title","isActive","isDefault","sortOrder","createdAt","updatedAt") '
            "VALUES ('qnr-w3','3rd Craft Toolkit Workshop',1,1,2,'2026-09-13','2026-09-13')"
        )
    for suffix in ("a", "b"):
        migrated.execute(
            'INSERT INTO "Questionnaire" '
            '("id","title","isActive","isDefault","sortOrder","createdAt","updatedAt") '
            f"VALUES ('qnr-{suffix}','Instrument {suffix}',1,0,3,'2026-09-13','2026-09-13')"
        )

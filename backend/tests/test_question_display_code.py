from __future__ import annotations

import uuid

from qv2_fixtures import connect, needs_db, run

pytestmark = needs_db


async def _instrument(client) -> str:
    qid = f"qdc{uuid.uuid4().hex[:10]}"
    await client.execute_raw(
        'INSERT INTO "Questionnaire" ("id", "title", "sortOrder", "updatedAt") VALUES ($1, $2, 1, now())',
        qid,
        f"Display codes {qid}",
    )
    return qid


async def _question(
    client,
    questionnaire: str,
    section: str,
    n: int,
    *,
    code: str | None = None,
    lineage: str | None = None,
) -> str:
    qid = f"qq{uuid.uuid4().hex[:12]}"
    await client.execute_raw(
        'INSERT INTO "QuestionnaireQuestion" ("id", "questionnaireId", "sectionCode", "sectionTitle", "prompt", "sortOrder", '
        '"displayCode", "lineageId", "createdAt", "updatedAt") '
        "VALUES ($1, $2, $3, $4, $5, $6, $7, $8, TIMESTAMP '2026-10-19 09:00:00' + $6 * INTERVAL '1 second', now())",
        qid,
        questionnaire,
        section,
        f"Section {section}",
        f"Question {n} of {section}",
        n,
        code,
        lineage,
    )
    return qid


async def _codes(client, ids: list[str]) -> list[str]:
    rows = await client.query_raw(
        'SELECT "id", "displayCode" FROM "QuestionnaireQuestion" WHERE "id" = ANY($1::text[])', ids
    )
    by_id = {str(r["id"]): r["displayCode"] for r in rows}
    return [by_id[i] for i in ids]


def test_the_next_code_steps_past_a_code_the_instrument_already_holds() -> None:
    async def go() -> None:
        client = await connect()
        q = await _instrument(client)
        first_f2 = await _question(client, q, "F2", 1)
        f = [await _question(client, q, "F", n) for n in range(1, 22)]
        second_f2 = await _question(client, q, "F2", 2)
        assert await _codes(client, [first_f2, f[19], f[20], second_f2]) == [
            "F21",
            "F20",
            "F22",
            "F23",
        ]
        await client.disconnect()

    run(go())

from __future__ import annotations

import json
import re
from dataclasses import dataclass, field
from datetime import UTC, datetime
from types import SimpleNamespace
from typing import Any

from app.core.db import db
from app.services import transcript_portal
from app.services.concurrency import gather_reads
from app.transcription.transcript import insight
from app.transcription.transcript.archive import (
    BATCH_CHARS,
    BATCHES_MAX,
    PASSAGE_OVERHEAD_CHARS,
    Passage,
    Recording,
)
from app.transcription.transcript.citations import CiteTurn

WORKSHOP = "WORKSHOP"
DESIGN_WORKSHOP = "DESIGN_WORKSHOP"
CRAFT = "CRAFT"
ARTISAN = "ARTISAN"
INTERVIEWS = "INTERVIEWS"
RECORDINGS = "RECORDINGS"
ALL = "ALL"
SHARED_KINDS: tuple[str, ...] = (WORKSHOP, CRAFT, ARTISAN, INTERVIEWS, RECORDINGS, ALL)
ONE_ID_KINDS = frozenset({WORKSHOP, DESIGN_WORKSHOP, CRAFT, ARTISAN})
MANY_ID_KINDS = frozenset({INTERVIEWS, RECORDINGS})

FULL = "FULL"
LEXICAL = "LEXICAL"
NO_MATCH = "NO_MATCH"

SCOPE_IDS_MAX = 200
SCOPE_MEDIA_MAX = 5_000
HITS_MAX = 600
TERMS_MAX = 24
CONSENT_PAGE = 24
PREFERRED_BOOST = 2.0

TURN_TSV = (
    "to_tsvector('english'::regconfig, coalesce(t.\"editedText\", t.\"machineText\") || ' ' || "
    'coalesce(t."editedEnglish", t."machineEnglish", \'\'))'
)
_CURRENT = 'JOIN "TranscriptVersion" v ON v."id" = t."versionId" AND v."supersededAt" IS NULL'
_WORD = re.compile(r"[^\W_]+", re.UNICODE)


class UnknownScope(ValueError):
    pass


@dataclass(frozen=True)
class Scope:
    kind: str
    id: str | None = None
    ids: tuple[str, ...] = ()


@dataclass
class Gathered:
    passages: list[Passage] = field(default_factory=list)
    retrieval: str = NO_MATCH
    readable: int = 0
    withheld: int = 0
    matches: int = 0
    capped: bool = False

    @property
    def truncated(self) -> bool:
        return self.capped or self.matches > HITS_MAX


class _Bind:
    def __init__(self) -> None:
        self.values: list[Any] = []

    def __call__(self, value: Any) -> str:
        self.values.append(value)
        return f"${len(self.values)}"


def scope_kinds() -> tuple[str, ...]:
    return SHARED_KINDS + tuple(transcript_portal.ARCHIVE_SCOPE_KINDS)


def checked(scope: Scope) -> Scope:
    if scope.kind not in scope_kinds():
        raise UnknownScope(scope.kind)
    if scope.kind in ONE_ID_KINDS and not (scope.id or "").strip():
        raise UnknownScope(scope.kind)
    if scope.kind in MANY_ID_KINDS:
        ids = tuple(dict.fromkeys(i.strip() for i in scope.ids if i and i.strip()))
        if not ids or len(ids) > SCOPE_IDS_MAX:
            raise UnknownScope(scope.kind)
        return Scope(scope.kind, None, ids)
    return Scope(scope.kind, (scope.id or "").strip() or None, ())


def _clause(scope: Scope, bind: _Bind) -> str:
    kind = scope.kind
    if kind == ALL:
        return "TRUE"
    if kind == RECORDINGS:
        return f'm."id" = ANY({bind(list(scope.ids))}::text[])'
    if kind == INTERVIEWS:
        return f'm."questionnaireInterviewId" = ANY({bind(list(scope.ids))}::text[])'
    one = bind(scope.id)
    if kind == WORKSHOP:
        return (
            f"(m.\"workshopId\" = {one} OR (lower(coalesce(m.\"linkedRecordType\", '')) = 'workshop' "
            f'AND m."linkedRecordId" = {one}) OR m."questionnaireInterviewId" IN (SELECT qi."id" FROM '
            f'"QuestionnaireInterview" qi WHERE qi."workshopId" = {one} AND qi."deletedAt" IS NULL))'
        )
    if kind == ARTISAN:
        return (
            f"(m.\"artisanId\" = {one} OR (lower(coalesce(m.\"linkedRecordType\", '')) = 'artisan' "
            f'AND m."linkedRecordId" = {one}) OR m."questionnaireInterviewId" IN (SELECT qa."interviewId" '
            f'FROM "QuestionnaireInterviewArtisan" qa WHERE qa."artisanId" = {one}))'
        )
    if kind == CRAFT:
        return (
            f'(m."craftId" = {one} OR m."artisanId" IN (SELECT a."id" FROM "Artisan" a WHERE a."craftId" = {one}) '
            f'OR m."questionnaireInterviewId" IN (SELECT qa."interviewId" FROM "QuestionnaireInterviewArtisan" qa '
            f'JOIN "Artisan" a ON a."id" = qa."artisanId" WHERE a."craftId" = {one}))'
        )
    portal = transcript_portal.archive_scope_sql(kind, "m", bind, str(scope.id))
    if portal is None:
        raise UnknownScope(kind)
    return portal


def _json(value: Any) -> Any:
    if isinstance(value, str | bytes):
        try:
            return json.loads(value)
        except ValueError:
            return None
    return value


def _moment(value: Any) -> datetime | None:
    if isinstance(value, datetime):
        return value if value.tzinfo else value.replace(tzinfo=UTC)
    if isinstance(value, str) and value.strip():
        try:
            parsed = datetime.fromisoformat(value.strip())
        except ValueError:
            return None
        return parsed if parsed.tzinfo else parsed.replace(tzinfo=UTC)
    return None


_MEDIA_COLUMNS = (
    'm."id", m."removedAt", m."uploadedById", m."derivation", m."linkedRecordType", m."linkedRecordId", '
    'm."artisanId", m."productId", m."toolId", m."workshopId", m."questionnaireInterviewId"'
)


async def scope_media(scope: Scope) -> tuple[list[Any], bool]:
    bind = _Bind()
    where = _clause(scope, bind)
    cap = bind(SCOPE_MEDIA_MAX + 1)
    rows = await db.query_raw(
        f'SELECT {_MEDIA_COLUMNS} FROM "MediaFile" m WHERE m."removedAt" IS NULL AND {where} '
        'AND EXISTS (SELECT 1 FROM "TranscriptVersion" sv WHERE sv."mediaFileId" = m."id" '
        'AND sv."supersededAt" IS NULL AND sv."turnCount" > 0) '
        f'ORDER BY m."recordedAt" DESC, m."id" LIMIT {cap}',
        *bind.values,
    )
    light = _light(rows)
    return light[:SCOPE_MEDIA_MAX], len(light) > SCOPE_MEDIA_MAX


def _light(rows: list[dict[str, Any]]) -> list[Any]:
    return [SimpleNamespace(**{**row, "derivation": _json(row.get("derivation"))}) for row in rows]


async def readable_media(rows: list[Any], viewer: Any) -> list[str]:
    allowed = await transcript_portal.readable_ids(rows, viewer)
    return [str(row.id) for row in rows if str(row.id) in allowed]


async def readable_ids_of(media_ids: list[str], viewer: Any) -> set[str]:
    if not media_ids:
        return set()
    rows = await db.query_raw(
        f'SELECT {_MEDIA_COLUMNS} FROM "MediaFile" m WHERE m."id" = ANY($1::text[])', media_ids
    )
    return set(await readable_media(_light(rows), viewer))


async def consented(media_ids: list[str]) -> tuple[list[str], int]:
    if not media_ids:
        return [], 0
    rows = await db.mediafile.find_many(where={"id": {"in": media_ids}})
    by_id = {str(row.id): row for row in rows}
    present = [by_id[i] for i in media_ids if i in by_id]
    if not present:
        return [], len(media_ids)
    verdicts = await gather_reads(*(transcript_portal.may_send(row) for row in present))
    allowed = [str(row.id) for row, (may, _refusal) in zip(present, verdicts, strict=True) if may]
    return allowed, len(media_ids) - len(allowed)


def query_terms(text: str) -> list[str]:
    words = [w.lower() for w in _WORD.findall(text or "") if len(w) >= 2]
    return list(dict.fromkeys(words))[:TERMS_MAX]


async def scope_size(media_ids: list[str]) -> int:
    rows = await db.query_raw(
        'SELECT coalesce(sum(length(coalesce(t."editedText", t."machineText")) + '
        f'length(coalesce(t."editedEnglish", t."machineEnglish", \'\')) + {PASSAGE_OVERHEAD_CHARS}), 0)::bigint AS size '
        f'FROM "TranscriptTurn" t {_CURRENT} WHERE t."mediaFileId" = ANY($1::text[])',
        media_ids,
    )
    return int((rows[0] if rows else {}).get("size") or 0)


async def lexical_hits(
    media_ids: list[str], terms: list[str], preferred: list[str]
) -> tuple[list[dict[str, Any]], int]:
    rows = await db.query_raw(
        "WITH q AS (SELECT to_tsquery('english', $2) AS tsq) "
        'SELECT t."versionId", t."mediaFileId", t."position", '
        f'ts_rank_cd({TURN_TSV}, q.tsq)::float8 * CASE WHEN t."mediaFileId" = ANY($3::text[]) '
        f"THEN {PREFERRED_BOOST}::float8 ELSE 1::float8 END AS score, count(*) OVER () AS matches "
        f'FROM "TranscriptTurn" t {_CURRENT}, q '
        f'WHERE t."mediaFileId" = ANY($1::text[]) AND {TURN_TSV} @@ q.tsq '
        'ORDER BY score DESC, t."id" LIMIT $4',
        media_ids,
        " | ".join(terms),
        preferred,
        HITS_MAX,
    )
    total = int(rows[0].get("matches") or 0) if rows else 0
    return [dict(row) for row in rows], total


_TURN_COLUMNS = (
    't."id", t."mediaFileId", t."position", t."startMs", t."speakerKey", '
    'coalesce(t."editedText", t."machineText") AS text, coalesce(t."editedEnglish", t."machineEnglish") AS english'
)


async def whole_turns(media_ids: list[str]) -> list[dict[str, Any]]:
    return await db.query_raw(
        f'SELECT {_TURN_COLUMNS}, 0::float8 AS score FROM "TranscriptTurn" t {_CURRENT} '
        'WHERE t."mediaFileId" = ANY($1::text[]) ORDER BY t."mediaFileId", t."position"',
        media_ids,
    )


async def hit_turns(hits: list[dict[str, Any]]) -> list[dict[str, Any]]:
    if not hits:
        return []
    return await db.query_raw(
        f"SELECT {_TURN_COLUMNS}, max(h.score) AS score "
        'FROM unnest($1::text[], $2::int[], $3::float8[]) AS h("versionId", "position", score) '
        'JOIN "TranscriptTurn" t ON t."versionId" = h."versionId" '
        'AND t."position" BETWEEN h."position" - 1 AND h."position" + 1 '
        'GROUP BY t."id" ORDER BY max(h.score) DESC, t."mediaFileId", t."position"',
        [str(h["versionId"]) for h in hits],
        [int(h["position"]) for h in hits],
        [float(h["score"] or 0) for h in hits],
    )


async def speaker_labels(media_ids: list[str]) -> dict[tuple[str, str], str]:
    order = await db.query_raw(
        'SELECT t."mediaFileId", t."speakerKey", min(t."position") AS first '
        f'FROM "TranscriptTurn" t {_CURRENT} WHERE t."mediaFileId" = ANY($1::text[]) '
        'AND t."speakerKey" IS NOT NULL GROUP BY 1, 2 ORDER BY 1, 3',
        media_ids,
    )
    named = await db.transcriptspeaker.find_many(where={"mediaFileId": {"in": media_ids}})
    names = {(s.mediaFileId, s.speakerKey): s for s in named if s.name}
    labels: dict[tuple[str, str], str] = {}
    counter: dict[str, int] = {}
    for row in order:
        media_id, key = str(row["mediaFileId"]), str(row["speakerKey"])
        counter[media_id] = counter.get(media_id, 0) + 1
        mapped = names.get((media_id, key))
        if mapped is not None:
            labels[(media_id, key)] = (
                f"{mapped.name} (researcher)" if mapped.role == "RESEARCHER" else mapped.name
            )
        else:
            labels[(media_id, key)] = f"Speaker {counter[media_id]}"
    return labels


async def recordings(media_ids: list[str]) -> dict[str, dict[str, Any]]:
    if not media_ids:
        return {}
    rows = await db.query_raw(
        'SELECT m."id", m."caption", m."originalFilename", m."recordedAt", m."createdAt", '
        'm."mediaType"::text AS "mediaType", qi."title" AS "interviewTitle" FROM "MediaFile" m '
        'LEFT JOIN "QuestionnaireInterview" qi ON qi."id" = m."questionnaireInterviewId" '
        'WHERE m."id" = ANY($1::text[])',
        media_ids,
    )
    out: dict[str, dict[str, Any]] = {}
    for row in rows:
        moment = _moment(row.get("recordedAt")) or _moment(row.get("createdAt"))
        title = next(
            (
                str(v).strip()
                for v in (
                    row.get("caption"),
                    row.get("interviewTitle"),
                    row.get("originalFilename"),
                )
                if v and str(v).strip()
            ),
            "Recording",
        )
        out[str(row["id"])] = {
            "mediaId": str(row["id"]),
            "title": title,
            "recordedAt": moment.isoformat() if moment else None,
            "recorded": insight.card_date(moment),
            "mediaType": row.get("mediaType"),
        }
    return out


async def passages_from(rows: list[dict[str, Any]]) -> list[Passage]:
    media_ids = list(dict.fromkeys(str(r["mediaFileId"]) for r in rows))
    labels, recs = await gather_reads(speaker_labels(media_ids), recordings(media_ids))
    made: dict[str, Recording] = {
        i: Recording(
            i, recs.get(i, {}).get("title", "Recording"), recs.get(i, {}).get("recorded", "")
        )
        for i in media_ids
    }
    out: list[Passage] = []
    for row in rows:
        media_id = str(row["mediaFileId"])
        key = row.get("speakerKey")
        speaker = labels.get((media_id, str(key)), "Speaker") if key else "Speaker"
        turn = CiteTurn(
            str(row["id"]),
            int(row.get("startMs") or 0),
            speaker,
            str(row.get("text") or ""),
            row.get("english"),
        )
        out.append(
            Passage(
                made[media_id], turn, int(row.get("position") or 0), float(row.get("score") or 0)
            )
        )
    return out


def _row_size(row: dict[str, Any]) -> int:
    return (
        len(str(row.get("text") or ""))
        + len(str(row.get("english") or ""))
        + PASSAGE_OVERHEAD_CHARS
    )


def _by_media(hits: list[dict[str, Any]]) -> list[str]:
    return list(dict.fromkeys(str(h["mediaFileId"]) for h in hits))


async def _lexical(readable: list[str], text: str, preferred: list[str], found: Gathered) -> None:
    terms = query_terms(text)
    if not terms:
        return
    hits, found.matches = await lexical_hits(readable, terms, preferred)
    if not hits:
        return
    found.retrieval = LEXICAL
    room = BATCH_CHARS * BATCHES_MAX
    ordered = _by_media(hits)
    kept: list[dict[str, Any]] = []
    rows: list[dict[str, Any]] = []
    for start in range(0, len(ordered), CONSENT_PAGE):
        allowed, refused = await consented(ordered[start : start + CONSENT_PAGE])
        found.withheld += refused
        allowed_set = set(allowed)
        kept.extend(h for h in hits if str(h["mediaFileId"]) in allowed_set)
        rows = await hit_turns(kept)
        if sum(_row_size(r) for r in rows) >= room:
            break
    found.passages = await passages_from(rows)


async def gather(
    scope: Scope, text: str, viewer: Any, *, preferred: list[str] | None = None
) -> Gathered:
    found = Gathered()
    rows, found.capped = await scope_media(checked(scope))
    readable = await readable_media(rows, viewer)
    found.readable = len(readable)
    if not readable:
        return found
    if await scope_size(readable) <= BATCH_CHARS:
        allowed, found.withheld = await consented(readable)
        if allowed:
            found.retrieval = FULL
            found.passages = await passages_from(await whole_turns(allowed))
        return found
    await _lexical(readable, text, list(preferred or []), found)
    return found


async def scope_label(scope: Scope) -> str:
    kind, one = scope.kind, scope.id
    if kind == ALL:
        return "Everything you can read"
    if kind == RECORDINGS:
        recs = await recordings(list(scope.ids))
        return (
            recs[scope.ids[0]]["title"]
            if len(scope.ids) == 1 and scope.ids[0] in recs
            else f"{len(scope.ids)} recordings"
        )
    if kind == INTERVIEWS:
        if len(scope.ids) == 1:
            rows = await db.query_raw(
                'SELECT "title" FROM "QuestionnaireInterview" WHERE "id" = $1', scope.ids[0]
            )
            return str(rows[0]["title"]) if rows and rows[0].get("title") else "1 interview"
        return f"{len(scope.ids)} interviews"
    sql: dict[str, str] = {
        WORKSHOP: 'SELECT "title" AS label FROM "Workshop" WHERE "id" = $1',
        CRAFT: 'SELECT "name" AS label FROM "Craft" WHERE "id" = $1',
        ARTISAN: 'SELECT "name" AS label FROM "Artisan" WHERE "id" = $1',
    }
    if kind in sql:
        rows = await db.query_raw(sql[kind], one)
        if not rows:
            raise UnknownScope(kind)
        return str(rows[0].get("label") or "")
    label = await transcript_portal.archive_scope_label(kind, str(one))
    if label is None:
        raise UnknownScope(kind)
    return label


async def section_focus(section_id: str) -> tuple[str, str, list[str]]:
    section = await db.query_raw(
        'SELECT "title" FROM "QuestionnaireSection" WHERE "id" = $1', section_id
    )
    if not section:
        raise UnknownScope("SECTION")
    prompts = await db.query_raw(
        'SELECT "prompt" FROM "QuestionnaireQuestion" WHERE "sectionId" = $1 AND "retiredAt" IS NULL '
        'ORDER BY "sortOrder" LIMIT 30',
        section_id,
    )
    targeted = await db.query_raw(
        'SELECT DISTINCT r."mediaFileId" FROM "QuestionnaireRecording" r '
        'JOIN "QuestionnaireRecordingTarget" g ON g."recordingId" = r."id" '
        'WHERE r."removedAt" IS NULL AND (g."sectionId" = $1 OR g."questionLineageId" IN '
        '(SELECT q."lineageId" FROM "QuestionnaireQuestion" q WHERE q."sectionId" = $1 AND q."lineageId" IS NOT NULL))',
        section_id,
    )
    title = str(section[0].get("title") or "")
    text = " ".join([title, *(str(p.get("prompt") or "") for p in prompts)])
    return title, text, [str(r["mediaFileId"]) for r in targeted]

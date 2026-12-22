from __future__ import annotations

import json
from collections.abc import Callable
from dataclasses import dataclass, field
from typing import Any

from app.transcription.contract import ApiKey
from app.transcription.transcript import gemini
from app.transcription.transcript.citations import (
    ANSWER_MAX_CHARS,
    QUESTION_MAX_CHARS,
    CiteTurn,
    short_ids_for,
    verify_citations,
)
from app.transcription.transcript.render import timestamp

PASSAGE_OVERHEAD_CHARS = 60
BATCH_CHARS = 160_000
BATCHES_MAX = 6
NOT_COVERED = "These recordings don't cover this."

ARCHIVE_SYSTEM = (
    "You answer a researcher's question about a set of recorded interviews, using ONLY the passages "
    "given. Passages are grouped by recording (id, title, date); each turn has an id, a time, a "
    "speaker, the original text and its English.\n"
    "THE MOST IMPORTANT RULE: answer only from these passages. Never use outside knowledge, never "
    "infer what a craft usually involves, never guess. If the passages do not answer the question, "
    "set covered to false and say so in one sentence.\n"
    "When they do: answer in plain English in at most six sentences. Where recordings agree or "
    "differ, say so and name the recording. Keep names, numbers and craft terms exactly. Cite every "
    "turn you used by its id, each with a short quote copied EXACTLY, character for character, from "
    "that turn's original or its English.\n"
    "Reply with JSON only, in the schema given."
)

MERGE_SYSTEM = (
    "You combine partial answers to one researcher's question. Each partial answer was written from "
    "a different batch of interview passages; the passages they cited are given, grouped by "
    "recording, each turn with an id, a time, a speaker, the original text and its English.\n"
    "THE MOST IMPORTANT RULE: answer only from these passages. Never use outside knowledge and never "
    "guess. If they do not answer the question, set covered to false and say so in one sentence.\n"
    "When they do: write one answer in plain English in at most six sentences. Where recordings agree "
    "or differ, say so and name the recording. Keep names, numbers and craft terms exactly. Cite every "
    "turn you used by its id, each with a short quote copied EXACTLY, character for character, from "
    "that turn's original or its English.\n"
    "Reply with JSON only, in the schema given."
)

ARCHIVE_SCHEMA: dict[str, Any] = {
    "type": "object",
    "properties": {
        "covered": {"type": "boolean"},
        "answer": {"type": "string"},
        "citations": {
            "type": "array",
            "items": {
                "type": "object",
                "properties": {"id": {"type": "string"}, "quote": {"type": "string"}},
                "required": ["id", "quote"],
            },
        },
    },
    "required": ["covered", "answer", "citations"],
}


@dataclass(frozen=True)
class Recording:
    media_id: str
    title: str
    recorded: str


@dataclass(frozen=True)
class Passage:
    recording: Recording
    turn: CiteTurn
    position: int
    end_ms: int = 0
    score: float = 0.0

    @property
    def size(self) -> int:
        return len(self.turn.text) + len(self.turn.english or "") + PASSAGE_OVERHEAD_CHARS


@dataclass(frozen=True)
class ArchiveCitation:
    media_id: str
    turn_id: str
    start_ms: int
    end_ms: int
    quote: str

    def as_json(self) -> dict[str, Any]:
        return {
            "mediaId": self.media_id,
            "turnId": self.turn_id,
            "startMs": self.start_ms,
            "endMs": self.end_ms,
            "quote": self.quote,
        }


@dataclass(frozen=True)
class Call:
    model: str | None
    input_tokens: int
    output_tokens: int
    cost_usd: float


@dataclass
class ArchiveResult:
    covered: bool
    answer: str
    citations: list[ArchiveCitation] = field(default_factory=list)
    model: str | None = None
    cost_usd: float = 0.0
    input_tokens: int = 0
    output_tokens: int = 0
    calls: int = 0


@dataclass(frozen=True)
class Plan:
    batches: list[list[Passage]]
    left_out: int

    @property
    def passages(self) -> list[Passage]:
        return [p for batch in self.batches for p in batch]

    @property
    def inline(self) -> bool:
        return len(self.batches) <= 1

    @property
    def media_ids(self) -> list[str]:
        return list(dict.fromkeys(p.recording.media_id for p in self.passages))


def clean_question(question: str) -> str:
    return " ".join(str(question or "").split())[:QUESTION_MAX_CHARS]


def pack(
    passages: list[Passage], *, batch_chars: int = BATCH_CHARS, batches_max: int = BATCHES_MAX
) -> Plan:
    batches: list[list[Passage]] = [[]]
    size = 0
    left_out = 0
    for passage in passages:
        if passage.size > batch_chars:
            left_out += 1
            continue
        if size + passage.size > batch_chars:
            if len(batches) >= batches_max:
                left_out += 1
                continue
            batches.append([])
            size = 0
        batches[-1].append(passage)
        size += passage.size
    return Plan([in_reading_order(b) for b in batches if b], left_out)


def in_reading_order(batch: list[Passage]) -> list[Passage]:
    first: dict[str, int] = {}
    for index, passage in enumerate(batch):
        first.setdefault(passage.recording.media_id, index)
    return sorted(batch, key=lambda p: (first[p.recording.media_id], p.position))


def context_message(batch: list[Passage], short: dict[str, str]) -> list[dict[str, Any]]:
    recordings: dict[str, dict[str, Any]] = {}
    for passage in batch:
        rec = passage.recording
        entry = recordings.get(rec.media_id)
        if entry is None:
            entry = {
                "id": f"r{len(recordings) + 1}",
                "title": rec.title,
                "date": rec.recorded,
                "turns": [],
            }
            recordings[rec.media_id] = entry
        entry["turns"].append(
            {
                "id": short[passage.turn.id],
                "time": timestamp(passage.turn.start_ms),
                "speaker": passage.turn.speaker,
                "original": passage.turn.text,
                "english": passage.turn.english or passage.turn.text,
            }
        )
    return list(recordings.values())


def verified(raw: Any, batch: list[Passage], by_short: dict[str, str]) -> list[ArchiveCitation]:
    quoted = (
        [item for item in raw if isinstance(item, dict) and item.get("quote")]
        if isinstance(raw, list)
        else []
    )
    by_turn = {p.turn.id: p for p in batch}
    found = verify_citations(quoted, [p.turn for p in batch], by_short)
    return [
        ArchiveCitation(
            by_turn[c.turn_id].recording.media_id,
            c.turn_id,
            c.start_ms,
            max(by_turn[c.turn_id].end_ms, c.start_ms),
            c.quote,
        )
        for c in found
        if c.quote and c.turn_id in by_turn
    ]


def parse(data: dict[str, Any], batch: list[Passage], by_short: dict[str, str]) -> ArchiveResult:
    citations = verified(data.get("citations"), batch, by_short)
    raw_answer = data.get("answer")
    answer = raw_answer.strip()[:ANSWER_MAX_CHARS] if isinstance(raw_answer, str) else ""
    if data.get("covered") is not True or not citations or not answer:
        return ArchiveResult(False, NOT_COVERED)
    return ArchiveResult(True, answer, citations)


def _call(
    system: str,
    payload: dict[str, Any],
    batch: list[Passage],
    *,
    keys: list[ApiKey],
    post: Callable[..., Any] | None,
    models: tuple[str, ...],
    spent: list[Call] | None,
) -> ArchiveResult:
    short = short_ids_for([p.turn for p in batch])
    by_short = {v: k for k, v in short.items()}
    reply = gemini.generate_json(
        system=system,
        user=json.dumps(
            {**payload, "recordings": context_message(batch, short)}, ensure_ascii=False
        ),
        keys=keys,
        schema=ARCHIVE_SCHEMA,
        models=models,
        post=post,
    )
    if spent is not None:
        spent.append(Call(reply.model, reply.input_tokens, reply.output_tokens, reply.cost_usd))
    result = parse(reply.data, batch, by_short)
    result.model = reply.model
    result.cost_usd = reply.cost_usd
    result.input_tokens = reply.input_tokens
    result.output_tokens = reply.output_tokens
    result.calls = 1
    return result


def _cited_passages(results: list[ArchiveResult], passages: list[Passage]) -> list[Passage]:
    cited = {c.turn_id for r in results for c in r.citations}
    return in_reading_order([p for p in passages if p.turn.id in cited])


def _merge_costs(target: ArchiveResult, parts: list[ArchiveResult]) -> ArchiveResult:
    target.cost_usd = round(target.cost_usd + sum(p.cost_usd for p in parts), 6)
    target.input_tokens += sum(p.input_tokens for p in parts)
    target.output_tokens += sum(p.output_tokens for p in parts)
    target.calls += sum(p.calls for p in parts)
    target.model = target.model or next((p.model for p in parts if p.model), None)
    return target


def answer(
    question: str,
    plan: Plan,
    *,
    keys: list[ApiKey],
    post: Callable[..., Any] | None = None,
    models: tuple[str, ...] = gemini.MODELS,
    spent: list[Call] | None = None,
) -> ArchiveResult:
    question = clean_question(question)
    if not plan.batches:
        return ArchiveResult(False, NOT_COVERED)
    ask = {"question": question}
    parts = [
        _call(ARCHIVE_SYSTEM, ask, batch, keys=keys, post=post, models=models, spent=spent)
        for batch in plan.batches
    ]
    if len(parts) == 1:
        return parts[0]
    covered = [p for p in parts if p.covered]
    if not covered:
        return _merge_costs(ArchiveResult(False, NOT_COVERED), parts)
    evidence = _cited_passages(covered, plan.passages)
    merge = {"question": question, "partialAnswers": [p.answer for p in covered]}
    final = _call(MERGE_SYSTEM, merge, evidence, keys=keys, post=post, models=models, spent=spent)
    return _merge_costs(final, parts)

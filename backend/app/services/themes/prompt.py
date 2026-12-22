from __future__ import annotations

import json
from collections.abc import Callable
from dataclasses import dataclass, field
from typing import Any

from app.transcription.contract import ApiKey
from app.transcription.transcript import gemini
from app.transcription.transcript.citations import (
    CiteTurn,
    context_message,
    short_ids_for,
    verify_citations,
)

SUGGESTIONS_MAX = 40
SPAN_TURNS_MAX = 8
RATIONALE_MAX = 300
THEME_TEXT_MAX = 400

THEME_SYSTEM = (
    "You help a field researcher code ONE recorded interview with a craft artisan in India against a "
    "codebook of themes. You are given the themes (id, name, description) and the transcript as numbered "
    "turns (id, time, speaker, original text, English).\n"
    "THE MOST IMPORTANT RULE: tag only what the transcript says. Never infer, never use outside knowledge, "
    "never guess. Leave out a theme the interview does not touch.\n"
    "For each passage that clearly speaks to a theme give: the theme id; the first and last turn ids of the "
    f"passage (at most {SPAN_TURNS_MAX} turns); a short quote copied EXACTLY, character for character, from "
    "one of those turns' original or English; a confidence between 0 and 1; and one plain sentence saying why.\n"
    f"Give at most {SUGGESTIONS_MAX} passages. Reply with JSON only, in the schema given."
)

THEME_SCHEMA: dict[str, Any] = {
    "type": "object",
    "properties": {
        "suggestions": {
            "type": "array",
            "items": {
                "type": "object",
                "properties": {
                    "theme": {"type": "string"},
                    "start": {"type": "string"},
                    "end": {"type": "string"},
                    "quote": {"type": "string"},
                    "confidence": {"type": "number"},
                    "why": {"type": "string"},
                },
                "required": ["theme", "start", "end", "quote", "confidence", "why"],
            },
        }
    },
    "required": ["suggestions"],
}


@dataclass(frozen=True)
class ThemeRef:
    id: str
    name: str
    description: str | None = None


@dataclass(frozen=True)
class Suggestion:
    theme_id: str
    start_turn_id: str
    end_turn_id: str
    quote: str
    confidence: float
    rationale: str


@dataclass
class SuggestResult:
    suggestions: list[Suggestion] = field(default_factory=list)
    model: str | None = None
    cost_usd: float = 0.0
    input_tokens: int = 0
    output_tokens: int = 0


def _clip(text: Any, limit: int) -> str:
    flat = " ".join(str(text or "").split())
    return flat if len(flat) <= limit else flat[: limit - 1] + "…"


def theme_ids_for(themes: list[ThemeRef]) -> dict[str, str]:
    return {theme.id: f"th{index + 1}" for index, theme in enumerate(themes)}


def themes_message(themes: list[ThemeRef], short: dict[str, str]) -> list[dict[str, str]]:
    return [
        {"id": short[t.id], "name": t.name, "description": _clip(t.description, THEME_TEXT_MAX)}
        for t in themes
    ]


def _confidence(value: Any) -> float:
    try:
        number = float(value)
    except (TypeError, ValueError):
        return 0.0
    return min(1.0, max(0.0, number))


def _verified_quote(quote: str, span: list[CiteTurn], short: dict[str, str]) -> str | None:
    by_short = {short[t.id]: t.id for t in span}
    for turn in span:
        found = verify_citations([{"id": short[turn.id], "quote": quote}], [turn], by_short)
        if found and found[0].quote:
            return found[0].quote
    return None


def parse(data: dict[str, Any], themes: list[ThemeRef], turns: list[CiteTurn]) -> list[Suggestion]:
    theme_short = {v: k for k, v in theme_ids_for(themes).items()}
    short = short_ids_for(turns)
    turn_short = {v: k for k, v in short.items()}
    position = {turn.id: index for index, turn in enumerate(turns)}
    out: list[Suggestion] = []
    seen: set[tuple[str, str, str]] = set()
    raw = data.get("suggestions") if isinstance(data, dict) else None
    for item in raw if isinstance(raw, list) else []:
        if not isinstance(item, dict):
            continue
        theme_id = theme_short.get(str(item.get("theme") or "").strip())
        start = turn_short.get(str(item.get("start") or "").strip())
        end = turn_short.get(str(item.get("end") or "").strip())
        quote = item.get("quote")
        if not theme_id or not start or not end or not isinstance(quote, str) or not quote.strip():
            continue
        low, high = sorted((position[start], position[end]))
        if high - low + 1 > SPAN_TURNS_MAX:
            continue
        span = turns[low : high + 1]
        verified = _verified_quote(quote, span, short)
        if verified is None:
            continue
        key = (theme_id, span[0].id, span[-1].id)
        if key in seen:
            continue
        seen.add(key)
        out.append(
            Suggestion(
                theme_id=theme_id,
                start_turn_id=span[0].id,
                end_turn_id=span[-1].id,
                quote=verified,
                confidence=_confidence(item.get("confidence")),
                rationale=_clip(item.get("why"), RATIONALE_MAX),
            )
        )
        if len(out) >= SUGGESTIONS_MAX:
            break
    return out


def suggest(
    themes: list[ThemeRef],
    turns: list[CiteTurn],
    *,
    keys: list[ApiKey],
    post: Callable[..., Any] | None = None,
    models: tuple[str, ...] = gemini.MODELS,
) -> SuggestResult:
    if not themes or not turns:
        return SuggestResult()
    short = short_ids_for(turns)
    reply = gemini.generate_json(
        system=THEME_SYSTEM,
        user=json.dumps(
            {
                "themes": themes_message(themes, theme_ids_for(themes)),
                "turns": context_message(turns, short),
            },
            ensure_ascii=False,
        ),
        keys=keys,
        schema=THEME_SCHEMA,
        models=models,
        post=post,
    )
    return SuggestResult(
        suggestions=parse(reply.data, themes, turns),
        model=reply.model,
        cost_usd=reply.cost_usd,
        input_tokens=reply.input_tokens,
        output_tokens=reply.output_tokens,
    )

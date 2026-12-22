from __future__ import annotations

from typing import Any

from app.services.report_model import DocumentBuilder, ParagraphBlock, ParaStyle, runs_of
from app.services.text_format import count_noun

FOLLOW_UP_WORDS = {
    "DECISION": "a take is waiting for a decision",
    "REDO": "marked to be asked again",
    "REVIEW": "marked for review",
}
NO_RECORDINGS = "No recordings were filed against this section."
NOT_ANSWERED = "The recordings filed here do not answer this section."


def section_label(section: dict[str, Any]) -> str:
    code, title = str(section.get("code") or "").strip(), str(section.get("title") or "").strip()
    return f"{code}. {title}" if code and title else (title or code)


def _clock(ms: Any) -> str:
    seconds = max(0, int(ms or 0)) // 1000
    return f"{seconds // 3600}:{seconds % 3600 // 60:02d}:{seconds % 60:02d}" if seconds >= 3600 else f"{seconds // 60}:{seconds % 60:02d}"


def _source(citation: dict[str, Any]) -> str:
    recording = citation.get("recording") or {}
    parts = [str(recording.get("title") or "Recording"), str(recording.get("recorded") or "")]
    return ", ".join(p for p in parts if p) + f", at {_clock(citation.get('startMs'))}"


def _quotes(doc: DocumentBuilder, citations: list[dict[str, Any]]) -> None:
    for citation in citations:
        quote = str(citation.get("quote") or "").strip()
        if not quote:
            continue
        doc.add(ParagraphBlock(runs=runs_of(f"“{quote}”"), style=ParaStyle.QUOTE))
        doc.para(_source(citation), style=ParaStyle.CAPTION)


def _withheld(doc: DocumentBuilder, n: int) -> None:
    if n > 0:
        doc.para(
            f"{count_noun(n, 'recording')} left out because consent was refused or withdrawn.",
            style=ParaStyle.NOTE,
        )


def _one(doc: DocumentBuilder, row: dict[str, Any], entry: dict[str, Any] | None, pending: str | None) -> None:
    doc.heading(section_label(row), 2)
    if entry is None:
        filed = int(row.get("recordings") or 0)
        quiet = f"{count_noun(filed, 'recording')} filed against this section." if filed else NO_RECORDINGS
        doc.para(pending or quiet, style=ParaStyle.NOTE)
        _withheld(doc, int(row.get("withheld") or 0))
        return
    if not entry.get("archiveAnswerId"):
        doc.para(NO_RECORDINGS, style=ParaStyle.NOTE)
    elif entry.get("covered") and entry.get("answer"):
        doc.para(entry["answer"])
        _quotes(doc, entry.get("citations") or [])
    else:
        doc.para(NOT_ANSWERED, style=ParaStyle.NOTE)
    _withheld(doc, int(entry.get("withheld") or 0))


def sections(
    doc: DocumentBuilder, rows: list[dict[str, Any]], entries: list[dict[str, Any]], *, pending: str | None
) -> None:
    if not rows:
        return
    doc.heading("Findings by section", 1)
    by_section = {str(e.get("sectionId")): e for e in entries if isinstance(e, dict)}
    for row in rows:
        _one(doc, row, by_section.get(str(row["sectionId"])), pending)


def _items(person: dict[str, Any]) -> list[str]:
    lines: list[str] = []
    unasked: list[str] = []
    for item in person.get("items") or []:
        kind = item.get("kind")
        if kind == "NOT_ASKED":
            unasked.append(str(item.get("code") or item.get("title") or ""))
        elif kind == "PARTIAL":
            lines.append(f"{section_label(item)}: {item.get('answered', 0)} of {item.get('total', 0)} questions answered")
        else:
            lines.append(f"{section_label(item)}: {FOLLOW_UP_WORDS.get(str(kind), 'to follow up')}")
    if unasked:
        lines.append(f"Not asked yet: {', '.join(u for u in unasked if u)}")
    return lines


def follow_ups(doc: DocumentBuilder, people: list[dict[str, Any]]) -> None:
    doc.heading("Outstanding follow-ups", 1)
    if not people:
        doc.para("Nothing is outstanding.", style=ParaStyle.NOTE)
        return
    for person in people:
        doc.add(ParagraphBlock(runs=runs_of(person.get("name") or "", bold=True)))
        doc.bullets(_items(person))


def consent(doc: DocumentBuilder, cover: dict[str, Any]) -> None:
    rows = cover.get("interviewees") or []
    refused = [r["name"] for r in rows if r.get("consent") == "REFUSED"]
    unasked = [r["name"] for r in rows if r.get("consent") == "NOT_ASKED"]
    withheld = int((cover.get("consents") or {}).get("withheldRecordings") or 0)
    doc.heading("Consent", 1)
    if not (refused or unasked or withheld):
        doc.para("Every interviewee has consent on file.", style=ParaStyle.NOTE)
        return
    if refused:
        doc.para("Refused or withdrawn", style=ParaStyle.LEAD)
        doc.bullets(refused)
    if unasked:
        doc.para("Not yet asked, so counted as given until they say otherwise", style=ParaStyle.LEAD)
        doc.bullets(unasked)
    _withheld(doc, withheld)

from __future__ import annotations

from dataclasses import dataclass
from typing import Any

from app.services.datareport.portal import current as current_portal
from app.services.field_visit_report import findings
from app.services.field_visit_report.contents import ANSWERED, PARTIAL, Contents
from app.services.field_visit_report.people import GRANTED, REFUSED
from app.services.report_model import (
    CoverBlock,
    DocumentBuilder,
    ImageGridBlock,
    ImageRef,
    MapBlock,
    MapPoint,
    MapPointKind,
    MetricRowBlock,
    ParaStyle,
    ReportDocument,
    ReportMeta,
    TableBlock,
    TableColumn,
    TocBlock,
    runs_of,
)
from app.services.text_format import count_noun

TITLE = "Field visit report"
CONSENT_WORDS = {GRANTED: "On file", REFUSED: "Refused or withdrawn"}
NOT_ASKED_WORD = "Not yet asked"
PORTRAIT_COLUMNS = 4


@dataclass(frozen=True)
class Pictures:
    photos: tuple[tuple[ImageRef, str], ...] = ()
    portraits: dict[str, ImageRef] | None = None


def _meta(contents: Contents, requester: str, generated: str) -> ReportMeta:
    title = contents.workshop.get("title") or TITLE
    return ReportMeta(
        title=title,
        subtitle=TITLE,
        author=requester,
        organisation=current_portal().name,
        workshop_id=str(contents.workshop.get("id") or ""),
        generated_at=generated,
        footer_text=f"{title} · {TITLE}",
    )


def _cover(doc: DocumentBuilder, contents: Contents, pictures: Pictures, requester: str, generated: str) -> None:
    w = contents.workshop
    questionnaire = contents.coverage.get("questionnaire") or {}
    rows = (
        ("Dates", w.get("dates") or ""),
        ("Place", w.get("place") or ""),
        ("Crafts", ", ".join(w.get("crafts") or [])),
        ("Questionnaire", questionnaire.get("title") or ""),
        ("Prepared by", requester),
    )
    doc.add(
        CoverBlock(
            title=doc.meta.title,
            subtitle=TITLE,
            org_lines=(current_portal().name,),
            hero_image=pictures.photos[0][0] if pictures.photos else None,
            info_rows=tuple((k, v) for k, v in rows if v),
            footer_lines=(f"Generated on {generated}",),
        )
    )
    doc.add(TocBlock())


def _venue_point(w: dict[str, Any]) -> MapPoint | None:
    lat, lon = w.get("latitude"), w.get("longitude")
    if lat is None or lon is None:
        return None
    return MapPoint(label=w.get("village") or w.get("place") or "Venue", lat=float(lat), lon=float(lon), kind=MapPointKind.VENUE)


def _home_points(places: list[dict[str, Any]]) -> list[MapPoint]:
    groups: dict[str, list[tuple[float, float]]] = {}
    for row in places:
        if row.get("latitude") is None or row.get("longitude") is None:
            continue
        label = str(row.get("village") or row.get("district") or row.get("place") or "").strip() or "Home"
        groups.setdefault(label, []).append((float(row["latitude"]), float(row["longitude"])))
    return [
        MapPoint(
            label=label,
            lat=sum(p[0] for p in spots) / len(spots),
            lon=sum(p[1] for p in spots) / len(spots),
            kind=MapPointKind.ARTISAN,
            count=len(spots),
        )
        for label, spots in groups.items()
    ]


def _map(contents: Contents) -> MapBlock | None:
    w = contents.workshop
    venue = _venue_point(w)
    points = ([venue] if venue else []) + _home_points(contents.places)
    state = str(w.get("state") or "").strip()
    if not points and not state:
        return None
    caption = "The venue and where the interviewees live." if points else f"{state}."
    return MapBlock(title="Where the visit took place", caption=caption, points=tuple(points), highlight=frozenset({state} - {""}))


def _glance(doc: DocumentBuilder, contents: Contents) -> None:
    c = contents.coverage
    sections = c.get("sections") or []
    reached = sum(1 for s in sections if s.get("interviews"))
    doc.heading("At a glance", 1)
    doc.add(
        MetricRowBlock(
            metrics=(
                ("Interviews", str(len(c.get("interviews") or [])), ""),
                ("Interviewees", str(len(c.get("interviewees") or [])), ""),
                ("Sections reached", f"{reached}/{len(sections)}" if sections else "0", ""),
                ("Photos", str(c.get("photos") or 0), ""),
            )
        )
    )
    if contents.workshop.get("description"):
        doc.para(contents.workshop["description"], style=ParaStyle.LEAD)
    block = _map(contents)
    if block is not None:
        doc.add(block)


def _people(doc: DocumentBuilder, contents: Contents, pictures: Pictures) -> None:
    rows = contents.coverage.get("interviewees") or []
    doc.heading("Who was interviewed", 1)
    if not rows:
        doc.para("No interviews were recorded at this workshop.", style=ParaStyle.NOTE)
        return
    doc.add(
        TableBlock(
            columns=(
                TableColumn("Name", 30.0),
                TableColumn("Lives in", 30.0),
                TableColumn("Craft", 22.0),
                TableColumn("Consent", 18.0),
            ),
            rows=tuple(
                (
                    runs_of(r["name"] + (f" ({r['localName']})" if r.get("localName") else ""), bold=True),
                    runs_of(r.get("place") or ""),
                    runs_of(r.get("craft") or ""),
                    runs_of(CONSENT_WORDS.get(r.get("consent") or "", NOT_ASKED_WORD)),
                )
                for r in rows
            ),
        )
    )
    faces = pictures.portraits or {}
    shown = tuple((faces[r["artisanId"]], r["name"]) for r in rows if r["artisanId"] in faces)
    if shown:
        doc.add(ImageGridBlock(images=shown, columns=PORTRAIT_COLUMNS))


def _codes(cells: list[dict[str, Any]], state: str, codes: dict[str, str]) -> str:
    picked = [c for c in cells if c["state"] == state]
    if state == PARTIAL:
        return ", ".join(f"{codes.get(c['sectionId'], '')} ({c['answered']}/{c['total']})" for c in picked)
    return ", ".join(codes.get(c["sectionId"], "") for c in picked)


def _coverage(doc: DocumentBuilder, contents: Contents) -> None:
    c = contents.coverage
    sections = c.get("sections") or []
    doc.heading("Coverage", 1)
    if not sections:
        doc.para("No questionnaire is linked to this workshop.", style=ParaStyle.NOTE)
        return
    doc.para("Interviews counts the interviews that reached a section. The other columns count interviewees.", style=ParaStyle.NOTE)
    doc.add(
        TableBlock(
            columns=(
                TableColumn("Section", 40.0),
                TableColumn("Interviews", 12.0, numeric=True),
                TableColumn("Answered", 12.0, numeric=True),
                TableColumn("Partly", 12.0, numeric=True),
                TableColumn("Not asked", 12.0, numeric=True),
                TableColumn("Follow-ups", 12.0, numeric=True),
            ),
            rows=tuple(
                (
                    runs_of(findings.section_label(s)),
                    *(runs_of(str(s.get(k) or 0)) for k in ("interviews", "answered", "partial", "skipped", "followUps")),
                )
                for s in sections
            ),
        )
    )
    interviews = c.get("interviews") or []
    if not interviews:
        return
    codes = {s["sectionId"]: s.get("code") or s.get("title") or "" for s in sections}
    doc.heading("By interview", 2)
    doc.add(
        TableBlock(
            columns=(
                TableColumn("Interview", 32.0),
                TableColumn("Date", 14.0),
                TableColumn("Answered", 27.0),
                TableColumn("Partly answered", 27.0),
            ),
            rows=tuple(
                (
                    runs_of(i.get("title") or ""),
                    runs_of(i.get("date") or ""),
                    runs_of(_codes(i["cells"], ANSWERED, codes)),
                    runs_of(_codes(i["cells"], PARTIAL, codes)),
                )
                for i in interviews
            ),
        )
    )


def _photos(doc: DocumentBuilder, contents: Contents, pictures: Pictures) -> None:
    if not pictures.photos:
        return
    doc.heading("Photos", 1)
    doc.add(ImageGridBlock(images=pictures.photos, columns=2))
    total = int(contents.coverage.get("photos") or 0)
    if total > len(pictures.photos):
        doc.para(f"Showing {len(pictures.photos)} of {count_noun(total, 'photo')}.", style=ParaStyle.NOTE)


def build(
    contents: Contents,
    entries: list[dict[str, Any]],
    pictures: Pictures,
    *,
    requester: str,
    generated: str,
    pending: str | None,
) -> ReportDocument:
    doc = DocumentBuilder(meta=_meta(contents, requester, generated))
    _cover(doc, contents, pictures, requester, generated)
    _glance(doc, contents)
    _people(doc, contents, pictures)
    _coverage(doc, contents)
    findings.sections(doc, contents.coverage.get("sections") or [], entries, pending=pending)
    findings.follow_ups(doc, contents.coverage.get("followUps") or [])
    findings.consent(doc, contents.coverage)
    _photos(doc, contents, pictures)
    return doc.build()

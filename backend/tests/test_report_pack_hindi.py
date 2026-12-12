from __future__ import annotations

import importlib
import io
import os
import re
from datetime import UTC, datetime
from typing import Any

import pytest
from pypdf import PdfReader

from app.services.datareport import i18n, pack, pdf_summary

NOW = datetime(2026, 11, 5, 10, 30, tzinfo=UTC)
DEVANAGARI = re.compile(r"[ऀ-ॿ]")


def _summary(locale: str) -> pdf_summary.Summary:
    t = i18n.translator(locale)
    return pdf_summary.Summary(
        portal_title="Design Workshop",
        folder="Bagru block printing",
        path="by-workshop/w1",
        generated_by="Explorer Admin",
        generated_at=NOW,
        data_version="12:3456",
        options=[
            (t("pack.option.answers", "Answers"), t("pack.answers.both", "Original and English"))
        ],
        kpis=[
            (t("pack.kpi.files", "Files"), "128", "3.2 GB"),
            (t("pack.kpi.coverage", "Coverage"), "64%", ""),
        ],
        media_by_type=[(t("pack.type.images", "Images"), 80, 1 << 30)],
        transcript_status=pack._status_bars(
            {"total": 4, "ready": 2, "translating": 1, "failed": 1}, t
        ),
        sections=[pdf_summary.SectionBar("Identity", 10, 2, 1)],
        coverage=[
            pdf_summary.Coverage(
                "Bagru",
                [("S1", "Identity"), ("S2", "Craft")],
                [
                    pdf_summary.CoverageRow(
                        "Kamla", "Dabu", 12, 40, 7, "3 of 4 ready", ["complete", "partial"]
                    )
                ],
            )
        ],
        quotes=[pdf_summary.Quote("Plain words", "", None, "clip.mp4")],
        pack_files=pack.pack_contents("Report.xlsx", "Summary.pdf", t),
        locale=locale,
    )


def _text(data: bytes) -> str:
    return "\n".join(page.extract_text() or "" for page in PdfReader(io.BytesIO(data)).pages)


def _harfbuzz() -> Any:
    return (
        importlib.import_module("uharfbuzz")
        if os.environ.get("CI")
        else pytest.importorskip("uharfbuzz")
    )


def _real_summary(locale: str) -> pdf_summary.Summary:
    summary = _summary(locale)
    summary.quotes = [
        pdf_summary.Quote("हम नील से रंगते हैं।", "We dye with indigo.", "Kamla", "talk.m4a"),
        pdf_summary.Quote(
            "यह हमारे दादा से आया।", "It came from our grandfather.", None, "Kamla · talk.m4a"
        ),
        pdf_summary.Quote("Plain words", "", None, "clip.mp4"),
    ]
    summary.folder = "बगरू (Bagru) · ब्लॉक प्रिंटिंग"
    summary.generated_by = "कमला देवी"
    summary.coverage[0].rows.append(
        pdf_summary.CoverageRow(
            "सीता: “दाबू”", "दाबू/Dabu", 3, 40, 2, "1 of 2 ready", ["missing", "complete"]
        )
    )
    summary.sections = [pdf_summary.SectionBar("पहचान (Identity)", 1, 1, 1)]
    return summary


def test_a_shaping_failure_falls_back_to_unshaped_and_never_breaks_the_pdf(monkeypatch, caplog):
    _harfbuzz()
    from reportlab.pdfgen import canvas
    from reportlab.platypus import paragraph

    def broken(*args: Any, **kwargs: Any) -> Any:
        raise AttributeError("'TTFont' object has no attribute 'hbAddPrivate'")

    monkeypatch.setattr(paragraph, "shapeFragWord", broken)
    real = canvas.Canvas.drawString

    def draw(
        self: Any, x: float, y: float, text: str, *args: Any, shaping: bool = False, **kwargs: Any
    ) -> Any:
        if shaping:
            raise KeyError(0)
        return real(self, x, y, text, *args, **kwargs)

    monkeypatch.setattr(canvas.Canvas, "drawString", draw)
    with caplog.at_level("WARNING", logger=pdf_summary.logger.name):
        data = pdf_summary.build(_real_summary("hi"))
    assert data.startswith(b"%PDF") and b"NotoSansDevanagari" in data
    assert any("unshaped" in r.getMessage() for r in caplog.records)
    assert DEVANAGARI.search(_text(data))
    assert pdf_summary.shaping()

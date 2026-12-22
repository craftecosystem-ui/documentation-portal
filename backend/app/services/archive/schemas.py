from __future__ import annotations

from typing import Annotated, Literal

from pydantic import Field

from app.schemas.common import APIModel

ScopeKind = Literal[
    "WORKSHOP", "DESIGN_WORKSHOP", "CRAFT", "ARTISAN", "INTERVIEWS", "RECORDINGS", "ALL"
]
RecordId = Annotated[str, Field(min_length=1, max_length=64)]


class ArchiveAskBody(APIModel):
    question: str = Field(min_length=3, max_length=500)
    scopeKind: ScopeKind
    scopeId: RecordId | None = None
    scopeIds: list[RecordId] = Field(default_factory=list, max_length=50)
    sectionId: RecordId | None = None


class ArchiveShareBody(APIModel):
    shared: bool

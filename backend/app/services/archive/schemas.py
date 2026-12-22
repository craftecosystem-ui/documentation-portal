from __future__ import annotations

from typing import Annotated, Literal

from pydantic import Field

from app.schemas.common import APIModel
from app.services.archive.scope import SCOPE_IDS_MAX

ScopeKind = Literal[
    "WORKSHOP", "DESIGN_WORKSHOP", "CRAFT", "ARTISAN", "INTERVIEWS", "RECORDINGS", "ALL"
]
RecordId = Annotated[str, Field(min_length=1, max_length=64)]


class ArchiveScopeBody(APIModel):
    kind: ScopeKind
    id: RecordId | None = None
    ids: list[RecordId] = Field(default_factory=list, max_length=SCOPE_IDS_MAX)


class ArchiveAskBody(APIModel):
    scope: ArchiveScopeBody
    question: str = Field(min_length=3, max_length=500)


class ArchiveSynthesisBody(APIModel):
    workshopId: RecordId
    workshopKind: Literal["WORKSHOP", "DESIGN_WORKSHOP"] = "WORKSHOP"
    sectionId: RecordId
    prompt: str | None = Field(default=None, max_length=500)


class ArchiveShareBody(APIModel):
    shared: bool

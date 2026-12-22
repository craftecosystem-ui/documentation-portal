from __future__ import annotations

from typing import Literal

from pydantic import Field, model_validator

from app.schemas.common import APIModel

TITLE_MAX = 120
NAME_MAX = 80
DESCRIPTION_MAX = 1_000
NOTE_MAX = 1_000
ID_MAX = 64
SUGGEST_MEDIA_MAX = 20
COLOUR_PATTERN = r"^#[0-9A-Fa-f]{6}$"

Scope = Literal["REPOSITORY", "WORKSHOP", "DESIGN_WORKSHOP", "CRAFT"]


class CodebookCreate(APIModel):
    title: str = Field(min_length=1, max_length=TITLE_MAX)
    description: str | None = Field(default=None, max_length=DESCRIPTION_MAX)
    scope: Scope
    scopeId: str | None = Field(default=None, max_length=ID_MAX)
    seedQuestionnaireId: str | None = Field(default=None, max_length=ID_MAX)


class CodebookPatch(APIModel):
    title: str | None = Field(default=None, min_length=1, max_length=TITLE_MAX)
    description: str | None = Field(default=None, max_length=DESCRIPTION_MAX)
    archived: bool | None = None
    version: int = Field(ge=0)


class ThemeCreate(APIModel):
    name: str = Field(min_length=1, max_length=NAME_MAX)
    description: str | None = Field(default=None, max_length=DESCRIPTION_MAX)
    colour: str | None = Field(default=None, pattern=COLOUR_PATTERN)
    parentId: str | None = Field(default=None, max_length=ID_MAX)


class ThemePatch(APIModel):
    name: str | None = Field(default=None, min_length=1, max_length=NAME_MAX)
    description: str | None = Field(default=None, max_length=DESCRIPTION_MAX)
    colour: str | None = Field(default=None, pattern=COLOUR_PATTERN)
    sortOrder: int | None = Field(default=None, ge=0, le=100_000)
    parentId: str | None = Field(default=None, max_length=ID_MAX)
    retired: bool | None = None


class TagCreate(APIModel):
    themeId: str = Field(min_length=1, max_length=ID_MAX)
    mediaId: str | None = Field(default=None, max_length=ID_MAX)
    startTurnId: str | None = Field(default=None, max_length=ID_MAX)
    endTurnId: str | None = Field(default=None, max_length=ID_MAX)
    answerId: str | None = Field(default=None, max_length=ID_MAX)
    note: str | None = Field(default=None, max_length=NOTE_MAX)

    @model_validator(mode="after")
    def one_target(self) -> TagCreate:
        passage = bool(self.mediaId and self.startTurnId and self.endTurnId)
        partial = bool(self.mediaId or self.startTurnId or self.endTurnId) and not passage
        if partial or passage == bool(self.answerId):
            raise ValueError("Tag either a passage (mediaId, startTurnId, endTurnId) or an answer (answerId).")
        return self

    @property
    def is_passage(self) -> bool:
        return bool(self.mediaId)


class TagDecision(APIModel):
    decision: Literal["ACCEPT", "REJECT"]
    note: str | None = Field(default=None, max_length=NOTE_MAX)


class SuggestionCreate(APIModel):
    mediaIds: list[str] = Field(min_length=1, max_length=SUGGEST_MEDIA_MAX)
    clientKey: str | None = Field(default=None, min_length=1, max_length=120)

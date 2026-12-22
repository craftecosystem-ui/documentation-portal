from __future__ import annotations

from datetime import datetime
from typing import Literal

from pydantic import Field, model_validator

from app.schemas.common import APIModel, LocationInput, require_location

AccessLevel = Literal["VIEW", "CONTRIBUTE", "EDIT"]

ANNOUNCE_MESSAGE_MAX = 2000
ANNOUNCE_RECIPIENTS_MAX = 200
ROSTER_ADD_MAX = 200
BUILD_SECTIONS_MAX = 60
BUILD_QUESTIONS_MAX = 120


class SetupQuestion(APIModel):
    prompt: str = Field(min_length=1, max_length=4000)
    helpText: str | None = Field(default=None, max_length=1000)
    isRequired: bool = False


class SetupSection(APIModel):
    title: str = Field(min_length=1, max_length=200)
    questions: list[SetupQuestion] = Field(default_factory=list, max_length=BUILD_QUESTIONS_MAX)


class SetupBuild(APIModel):
    title: str = Field(min_length=1, max_length=200)
    sections: list[SetupSection] = Field(min_length=1, max_length=BUILD_SECTIONS_MAX)


class SetupQuestionnaire(APIModel):
    cloneFromId: str | None = Field(default=None, min_length=1, max_length=64)
    title: str | None = Field(default=None, max_length=200)
    build: SetupBuild | None = None

    @model_validator(mode="after")
    def _one_source(self) -> SetupQuestionnaire:
        if bool(self.cloneFromId) == bool(self.build):
            raise ValueError("Choose a questionnaire to copy, or build one, not both.")
        return self


class RosterGrant(APIModel):
    userId: str = Field(min_length=1, max_length=64)
    accessLevel: AccessLevel


class SetupRoster(APIModel):
    copyFromWorkshopId: str | None = Field(default=None, min_length=1, max_length=64)
    add: list[RosterGrant] = Field(default_factory=list, max_length=ROSTER_ADD_MAX)


class SetupPlaceholder(APIModel):
    name: str = Field(min_length=1, max_length=120)
    craftId: str | None = Field(default=None, min_length=1, max_length=64)


class AnnounceIn(APIModel):
    userIds: list[str] = Field(min_length=1, max_length=ANNOUNCE_RECIPIENTS_MAX)
    message: str | None = Field(default=None, max_length=ANNOUNCE_MESSAGE_MAX)


class WorkshopSetupIn(APIModel):
    clientKey: str = Field(min_length=8, max_length=200)
    title: str = Field(min_length=1, max_length=220)
    startDate: datetime
    endDate: datetime | None = None
    place: str = Field(min_length=1, max_length=180)
    location: LocationInput
    craftIds: list[str] = Field(default_factory=list, max_length=50)
    questionnaire: SetupQuestionnaire | None = None
    roster: SetupRoster = Field(default_factory=SetupRoster)
    placeholder: SetupPlaceholder | None = None
    announce: AnnounceIn | None = None

    _location_required = model_validator(mode="after")(require_location)

    @model_validator(mode="after")
    def _ends_after_start(self) -> WorkshopSetupIn:
        if self.endDate is not None and self.endDate < self.startDate:
            raise ValueError("The visit ends before it starts. Check the dates.")
        return self


class AnnouncementPreviewIn(APIModel):
    title: str = Field(min_length=1, max_length=220)
    startDate: datetime | None = None
    endDate: datetime | None = None
    place: str | None = Field(default=None, max_length=180)
    message: str | None = Field(default=None, max_length=ANNOUNCE_MESSAGE_MAX)

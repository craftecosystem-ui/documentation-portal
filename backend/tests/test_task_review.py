import asyncio
import sys
from collections.abc import AsyncIterator
from contextlib import asynccontextmanager
from datetime import UTC, datetime
from types import SimpleNamespace
from typing import Any

import httpx
import pytest
from fastapi import FastAPI

import app.api.routes.tasks as tasks_module
import app.core.db as core_db
from app.api.router import api_router
from app.api.routes.tasks import (
    SUBMITTED,
    derive_progress,
)
from app.core import deps

MASTER_ID = "u_master"
ADMIN_ID = "u_admin"
OTHER_ADMIN_ID = "u_other_admin"
WORKER_ID = "u_worker"

NOW = datetime(2026, 9, 14, 6, 0, tzinfo=UTC)


def _user(role: str, user_id: str) -> SimpleNamespace:
    return SimpleNamespace(
        id=user_id,
        email=f"{user_id}@example.test",
        name=role.title().replace("_", " "),
        role=role,
        canReview=False,
        canDownloadDataset=False,
        canViewProvenance=False,
    )


PEOPLE: dict[str, SimpleNamespace] = {
    MASTER_ID: _user("MASTER_ADMIN", MASTER_ID),
    ADMIN_ID: _user("ADMIN", ADMIN_ID),
    OTHER_ADMIN_ID: _user("ADMIN", OTHER_ADMIN_ID),
    WORKER_ID: _user("RESEARCHER", WORKER_ID),
}

_ID_FOR_ROLE = {"MASTER_ADMIN": MASTER_ID, "ADMIN": ADMIN_ID, "RESEARCHER": WORKER_ID}

MANAGER_ROLES = ("ADMIN", "MASTER_ADMIN")


def _task(**overrides: Any) -> SimpleNamespace:
    row = {
        "id": "t1",
        "title": "Sections C and D at Bagru",
        "description": None,
        "status": "OPEN",
        "dueAt": None,
        "completedAt": None,
        "recordType": None,
        "recordId": None,
        "workshopId": None,
        "recordTypes": [],
        "artisanIds": [],
        "sectionIds": [],
        "targetCount": None,
        "progressCount": 0,
        "batchId": None,
        "assigneeId": WORKER_ID,
        "createdById": ADMIN_ID,
        "createdAt": datetime(2026, 9, 1, tzinfo=UTC),
        "updatedAt": datetime(2026, 9, 1, tzinfo=UTC),
        "assignee": PEOPLE[WORKER_ID],
        "createdBy": PEOPLE[ADMIN_ID],
        "workshop": None,
    }
    row.update(overrides)
    return SimpleNamespace(**row)


class _Delegate:
    def __init__(self, row: Any = None, rows: list | None = None, count: int = 0) -> None:
        self.row = row
        self.rows = rows or []
        self.count_value = count
        self.updates: list[dict] = []
        self.queries: list[dict] = []

    async def find_unique(self, where: dict, include: dict | None = None) -> Any:
        return self.row

    async def find_first(self, where: dict, include: dict | None = None) -> Any:
        return self.row

    async def find_many(self, where: dict | None = None, **_: Any) -> list:
        self.queries.append(where or {})
        return list(self.rows)

    async def count(self, where: dict | None = None, **_: Any) -> int:
        return self.count_value

    async def create(self, data: dict, include: dict | None = None) -> Any:
        return _task(**{key: value for key, value in data.items() if key != "id"})

    async def update(self, where: dict, data: dict, include: dict | None = None) -> Any:
        self.updates.append(data)
        merged = {key: value for key, value in data.items() if not isinstance(value, dict)}
        return _task(**{**vars(self.row), **merged}) if self.row else _task(**merged)


class _UserDelegate(_Delegate):
    async def find_unique(self, where: dict, include: dict | None = None) -> Any:
        return PEOPLE.get(where.get("id"))


class _ChangeLog:
    def __init__(self) -> None:
        self.created: list[dict] = []

    async def create(self, data: dict, **_: Any) -> Any:
        self.created.append(data)
        return SimpleNamespace(**data)

    async def find_many(self, **_: Any) -> list:
        return []


_CURRENT: dict[str, Any] = {"user": None}


def _build_app() -> FastAPI:
    application = FastAPI()
    application.include_router(api_router)
    application.dependency_overrides[deps.get_current_user] = lambda: _CURRENT["user"]
    return application


_APP = _build_app()


@asynccontextmanager
async def _same_client(client: Any) -> AsyncIterator[Any]:
    yield client


class _Board:
    def __init__(self, monkeypatch: pytest.MonkeyPatch) -> None:
        self.assignedtask = _Delegate(_task())
        self.user = _UserDelegate()
        self.taskstatuschange = _ChangeLog()
        fake_db = SimpleNamespace(
            assignedtask=self.assignedtask,
            user=self.user,
            workshop=_Delegate(),
            artisan=_Delegate(),
            questionnairesection=_Delegate(),
            questionnaireresponse=_Delegate(),
            questionnaireinterview=_Delegate(),
            productdocumentation=_Delegate(),
            tooldocumentation=_Delegate(),
            process=_Delegate(),
            mediafile=_Delegate(),
            taskstatuschange=self.taskstatuschange,
        )
        fake_db.tx = lambda: _same_client(fake_db)
        real_db = core_db.db
        monkeypatch.setattr(core_db, "db", fake_db)
        for module in list(sys.modules.values()):
            is_app = getattr(module, "__name__", "").startswith("app.")
            if is_app and getattr(module, "db", None) is real_db:
                monkeypatch.setattr(module, "db", fake_db)

    def holding(self, **overrides: Any) -> _Board:
        self.assignedtask.row = _task(**overrides)
        self.assignedtask.updates.clear()
        return self

    def listing(self, *rows: Any) -> _Board:
        self.assignedtask.rows = list(rows)
        return self

    def as_(self, role: str, user_id: str | None = None) -> _Board:
        _CURRENT["user"] = PEOPLE[user_id] if user_id else PEOPLE[_ID_FOR_ROLE[role]]
        return self

    def _call(self, method: str, path: str, body: dict | None = None) -> httpx.Response:
        async def run() -> httpx.Response:
            transport = httpx.ASGITransport(app=_APP)
            async with httpx.AsyncClient(transport=transport, base_url="http://tasks.test") as c:
                return await c.request(method, f"/api/tasks{path}", json=body)

        return asyncio.run(run())

    def get(self, path: str) -> httpx.Response:
        return self._call("GET", path)

    def patch(self, path: str, body: dict) -> httpx.Response:
        return self._call("PATCH", path, body)


@pytest.fixture
def board(monkeypatch: pytest.MonkeyPatch):
    b = _Board(monkeypatch)
    yield b
    _CURRENT["user"] = None


def test_an_assignees_mark_done_lands_in_review_and_the_response_says_so(board: _Board) -> None:
    mine = board.holding(assigneeId=WORKER_ID).as_("RESEARCHER")
    response = mine.patch("/t1", {"status": "DONE"})

    assert response.status_code == 200, response.text
    assert board.assignedtask.updates[0]["status"] == SUBMITTED
    body = response.json()
    assert body["status"] == SUBMITTED
    assert body["statusLabel"] == "Under review"
    assert body["isAwaitingReview"] is True


@pytest.mark.parametrize("role", MANAGER_ROLES)
def test_an_admin_approves_a_submitted_task(board: _Board, role: str) -> None:
    response = board.holding(status=SUBMITTED).as_(role).patch("/t1", {"status": "DONE"})

    assert response.status_code == 200, response.text
    assert board.assignedtask.updates[0]["status"] == "DONE"
    assert response.json()["statusLabel"] == "Approved"


def test_a_demoted_task_creator_may_not_approve_submitted_work(board: _Board) -> None:
    demoted = _user("PROFESSOR", "u_demoted")
    PEOPLE[demoted.id] = demoted

    response = (
        board.holding(status=SUBMITTED, createdById=demoted.id)
        .as_("PROFESSOR", demoted.id)
        .patch("/t1", {"status": "DONE"})
    )

    assert response.status_code == 403, response.text
    assert board.assignedtask.updates == []


@pytest.mark.parametrize("back_to", ["OPEN", "IN_PROGRESS"])
def test_a_manager_may_send_submitted_work_back(board: _Board, back_to: str) -> None:
    response = (
        board.holding(status=SUBMITTED, completedAt=datetime(2026, 9, 10, tzinfo=UTC))
        .as_("ADMIN")
        .patch("/t1", {"status": back_to, "statusReason": "  Two sections are still empty.  "})
    )

    assert response.status_code == 200, response.text
    written = board.assignedtask.updates[0]
    assert written["status"] == back_to
    assert written["completedAt"] is None
    assert "statusReason" not in written
    assert board.taskstatuschange.created == [
        {
            "taskId": "t1",
            "fromStatus": SUBMITTED,
            "toStatus": back_to,
            "reason": "Two sections are still empty.",
            "actorId": ADMIN_ID,
        }
    ]


def test_an_assignee_may_withdraw_their_own_submission(board: _Board) -> None:
    response = (
        board.holding(status=SUBMITTED, assigneeId=WORKER_ID)
        .as_("RESEARCHER")
        .patch("/t1", {"status": "IN_PROGRESS"})
    )

    assert response.status_code == 200, response.text
    assert board.assignedtask.updates[0]["status"] == "IN_PROGRESS"
    assert board.assignedtask.updates[0]["completedAt"] is None


@pytest.mark.parametrize("attempt", ["OPEN", "IN_PROGRESS", "DONE", SUBMITTED])
def test_an_assignee_cannot_touch_the_status_of_an_approved_task(
    board: _Board, attempt: str
) -> None:
    response = (
        board.holding(status="DONE", assigneeId=WORKER_ID, completedAt=NOW)
        .as_("RESEARCHER")
        .patch("/t1", {"status": attempt})
    )

    assert response.status_code == 403, response.text
    refusal = "Only the task creator or an admin can reopen an approved task"
    assert response.json()["detail"] == refusal
    assert board.assignedtask.updates == []


def test_a_manager_may_still_reopen_an_approved_task(board: _Board) -> None:
    response = (
        board.holding(status="DONE", completedAt=NOW).as_("ADMIN").patch("/t1", {"status": "OPEN"})
    )

    assert response.status_code == 200, response.text
    assert board.assignedtask.updates[0]["status"] == "OPEN"
    assert board.assignedtask.updates[0]["completedAt"] is None


def test_an_admin_finishing_their_own_self_assigned_task_needs_no_second_signature(
    board: _Board,
) -> None:
    response = (
        board.holding(assigneeId=ADMIN_ID, createdById=ADMIN_ID)
        .as_("ADMIN")
        .patch("/t1", {"status": "DONE"})
    )

    assert response.status_code == 200, response.text
    assert board.assignedtask.updates[0]["status"] == "DONE"


def _run(coro):
    return asyncio.run(coro)


def test_a_task_with_no_measurable_scope_never_derives_a_zero(
    monkeypatch: pytest.MonkeyPatch,
) -> None:
    scopeless = _task(id="t1", recordTypes=[], sectionIds=[])
    measurable = _task(id="t2", recordTypes=["tool"], targetCount=10, workshopId="w1")
    monkeypatch.setattr(tasks_module, "_count_records", lambda *a: _done(4))

    alone = _run(derive_progress([scopeless]))
    together = _run(derive_progress([scopeless, measurable]))

    assert alone.get("t1", {}).get("derivedCount") is None
    assert together["t1"]["derivedCount"] is None
    assert together["t1"]["derivedTarget"] is None
    assert together["t2"]["derivedCount"] == 4
    assert together["t2"]["derivedTarget"] == 10


def _done(value: Any):
    async def coro() -> Any:
        return value

    return coro()

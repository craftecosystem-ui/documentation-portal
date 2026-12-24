import asyncio
import sys
from datetime import UTC, datetime
from types import SimpleNamespace

import pytest

import scripts.reconcile_interview_set_keys as reconcile

W3 = "qnr_3rd_craft_toolkit_workshop"


def _interview(iv_id: str, questionnaire_id: str, artisan_ids: list[str], *, day: int = 1,
               stored_key: str | None = None) -> SimpleNamespace:
    return SimpleNamespace(
        id=iv_id,
        questionnaireId=questionnaire_id,
        artisanSetKey=stored_key,
        createdAt=datetime(2026, 6, day, 9, 0, tzinfo=UTC),
        artisans=[SimpleNamespace(artisanId=aid) for aid in artisan_ids],
    )


class _InterviewDelegate:
    def __init__(self, rows: list, log: list, *, reconstructed: int = 0) -> None:
        self._rows = rows
        self._log = log
        self._reconstructed = reconstructed

    async def count(self, where=None):
        return self._reconstructed

    async def find_many(self, **_kwargs):
        return list(self._rows)

    async def update_many(self, where=None, data=None):
        self._log.append(("interview.update_many", where, data))
        return len(self._rows)

    async def update(self, where=None, data=None):
        self._log.append(("interview.update", where, data))
        return

    async def delete(self, where=None):
        self._log.append(("interview.delete", where))
        return


class _MediaDelegate:
    def __init__(self, counts: dict[str, int], log: list) -> None:
        self._counts = counts
        self._log = log

    async def count(self, where=None):
        return self._counts.get((where or {}).get("questionnaireInterviewId"), 0)

    async def update_many(self, where=None, data=None):
        self._log.append(("media.update_many", where, data))
        return 0


class _ResponseDelegate:
    def __init__(self, rows: list, log: list) -> None:
        self._rows = rows
        self._log = log

    async def find_many(self, where=None, **_kwargs):
        interview_id = (where or {}).get("interviewId")
        return [r for r in self._rows if r.interviewId == interview_id]

    async def find_first(self, where=None, **_kwargs):
        for row in self._rows:
            if row.interviewId == (where or {}).get("interviewId") and row.questionId == (
                where or {}
            ).get("questionId"):
                return row
        return None

    async def update(self, where=None, data=None):
        self._log.append(("response.update", where, data))
        return


class _Counted:
    def __init__(self, n: int) -> None:
        self.n = n

    async def count(self, where=None):
        return self.n


class _Db:
    def __init__(self, interviews: list, *, media_counts=None, responses=None, recordings: int = 0,
                 reconstructed: int = 0) -> None:
        self.log: list = []
        self.questionnaireinterview = _InterviewDelegate(interviews, self.log, reconstructed=reconstructed)
        self.mediafile = _MediaDelegate(media_counts or {}, self.log)
        self.questionnaireresponse = _ResponseDelegate(responses or [], self.log)
        self.questionnairerecording = _Counted(recordings)


def _run(monkeypatch, interviews: list, *, execute: bool, **db_kwargs) -> _Db:
    fake = _Db(interviews, **db_kwargs)

    async def _noop() -> None:
        return None

    monkeypatch.setattr(reconcile, "db", fake)
    monkeypatch.setattr(reconcile, "connect_db", _noop)
    monkeypatch.setattr(reconcile, "disconnect_db", _noop)
    argv = ["reconcile_interview_set_keys"] + (["--execute"] if execute else [])
    monkeypatch.setattr(sys, "argv", argv)
    asyncio.run(reconcile.main())
    return fake


def test_a_dry_run_writes_nothing_at_all(monkeypatch):
    keeper = _interview("iv-keep", W3, ["a1"], day=1)
    loser = _interview("iv-drop", W3, ["a1"], day=2)
    fake = _run(monkeypatch, [keeper, loser], execute=False, media_counts={"iv-keep": 2})
    assert fake.log == []


@pytest.mark.parametrize("v2_rows", [{"recordings": 1}, {"reconstructed": 1}])
def test_execute_refuses_once_questionnaire_v2_rows_exist(monkeypatch, capsys, v2_rows):
    keeper = _interview("iv-keep", W3, ["a1"], day=1)
    loser = _interview("iv-drop", W3, ["a1"], day=2)
    fake = _run(monkeypatch, [keeper, loser], execute=True, media_counts={"iv-keep": 2}, **v2_rows)
    assert fake.log == []
    assert "REFUSED" in capsys.readouterr().out

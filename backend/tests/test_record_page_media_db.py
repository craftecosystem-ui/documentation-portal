from __future__ import annotations

import uuid
from typing import Any

from app.core.db import db
from app.core.user_fields import EMBEDDED_USER_FIELDS
from tests.test_transcribe_recordings_db import Stage, _run, needs_db

pytestmark = needs_db


async def _picture(stage: Stage, **link: Any) -> str:
    owner, key = stage.users["owner"].id, uuid.uuid4().hex
    made = await db.mediafile.create(data={
        "originalFilename": f"{key}.jpg", "mediaType": "IMAGE", "mimeType": "image/jpeg", "sizeBytes": 10,
        "objectKey": f"media/{owner}/{key}/a.jpg", "bucket": "test", "url": f"https://cdn.example.test/{key}.jpg",
        "uploadedById": owner, **link,
    })
    return made.id


async def _check(stage: Stage, path: str, lists: Any) -> None:
    for who, allowed in (("owner", True), ("grantee", True), ("professor", True), ("stranger", False)):
        answer = await stage.call(who, "GET", path)
        assert answer.status_code == 200, (who, answer.text)
        for (item,) in lists(answer.json()):
            assert bool(item.get("url")) is allowed, who
            assert item["uploadedBy"]["name"] == "Test owner", who
            assert set(item["uploadedBy"]) <= EMBEDDED_USER_FIELDS, who
        if not allowed:
            assert "cdn.example.test" not in answer.text


def test_a_process_page_shows_its_files_to_who_may_see_them() -> None:
    async def work(stage: Stage) -> None:
        await stage.people()
        owner = stage.users["owner"].id
        product = await db.productdocumentation.create(data={
            "craftName": "Dabu", "place": "Bagru", "artisanName": "Kamla", "productName": "Sari", "createdById": owner,
        })
        process = await db.process.create(data={"name": "Dyeing", "productId": product.id, "createdById": owner})
        step = await db.processstep.create(data={"processId": process.id, "name": "Dip", "stepType": "SEQUENTIAL", "sortOrder": 1})
        await _picture(stage, linkedRecordType="process", linkedRecordId=process.id)
        await _picture(stage, linkedRecordType="processstep", linkedRecordId=step.id)
        await _check(stage, f"/processes/{process.id}", lambda page: (page["media"], page["steps"][0]["media"]))

    _run(work)


def test_an_interview_page_shows_its_files_to_who_may_see_them() -> None:
    async def work(stage: Stage) -> None:
        await stage.people()
        form = await db.questionnaire.find_first(where={"isActive": True})
        interview = await db.questionnaireinterview.create(data={
            "title": "Interview", "questionnaireId": form.id, "createdById": stage.users["owner"].id,
        })
        await _picture(stage, questionnaireInterviewId=interview.id)
        await _check(stage, f"/questionnaire/interviews/{interview.id}", lambda page: (page["media"],))

    _run(work)

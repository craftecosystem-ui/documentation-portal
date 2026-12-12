import logging
from typing import Any

from fastapi import APIRouter, Depends, Query, Response
from fastapi.encoders import jsonable_encoder

from app.core.db import db
from app.core.deps import get_current_user, require_master_admin
from app.schemas.feedback import FeedbackUpsertRequest
from app.services.concurrency import gather_reads

router = APIRouter(prefix="/feedback", tags=["feedback"])

logger = logging.getLogger(__name__)

FEEDBACK_TAKE = 200


FEEDBACK_FIELDS = (
    "rating",
    "easeOfUse",
    "reliability",
    "performance",
    "design",
    "features",
    "recommend",
    "comment",
    "likeMost",
    "improve",
    "bugs",
    "featureRequests",
    "role",
)


def _serialize(row: Any) -> dict[str, Any]:
    user = getattr(row, "user", None)
    data: dict[str, Any] = {
        "id": row.id,
        "userId": row.userId,
        "createdAt": jsonable_encoder(row.createdAt),
        "updatedAt": jsonable_encoder(row.updatedAt),
    }
    for field in FEEDBACK_FIELDS:
        data[field] = getattr(row, field, None)
    data["user"] = (
        None
        if user is None
        else {
            "id": user.id,
            "name": user.name,
            "email": user.email,
            "role": getattr(user.role, "value", user.role),
        }
    )
    return data


@router.get("/me")
async def my_feedback(current_user: Any = Depends(get_current_user)) -> dict[str, Any]:
    feedback = await db.feedback.find_unique(where={"userId": current_user.id})
    return _serialize(feedback) if feedback else {}


@router.put("/me")
async def upsert_my_feedback(
    payload: FeedbackUpsertRequest,
    current_user: Any = Depends(get_current_user),
) -> dict[str, Any]:
    fields = {field: getattr(payload, field) for field in FEEDBACK_FIELDS}
    feedback = await db.feedback.upsert(
        where={"userId": current_user.id},
        data={
            "create": {**fields, "user": {"connect": {"id": current_user.id}}},
            "update": fields,
        },
    )
    return _serialize(feedback)


@router.get("")
async def list_feedback(
    response: Response,
    _: Any = Depends(require_master_admin),
    page: int = Query(1, ge=1),
    pageSize: int = Query(FEEDBACK_TAKE, ge=1, le=FEEDBACK_TAKE),
) -> list[dict[str, Any]]:
    skip = (page - 1) * pageSize
    total, rows = await gather_reads(
        db.feedback.count(),
        db.feedback.find_many(
            order=[{"updatedAt": "desc"}, {"id": "desc"}],
            include={"user": True},
            skip=skip,
            take=pageSize,
        ),
    )
    truncated = total > skip + len(rows)
    response.headers["X-Total-Count"] = str(total)
    response.headers["X-Truncated"] = "true" if truncated else "false"
    if truncated and page == 1 and pageSize == FEEDBACK_TAKE:
        logger.error(
            "GET /feedback returned %s of %s rows to a caller that asked for no page; the master "
            "admin's feedback screen is showing an incomplete list and cannot say so",
            len(rows),
            total,
        )
    return [_serialize(row) for row in rows]

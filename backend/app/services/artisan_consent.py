from __future__ import annotations

from collections.abc import Sequence
from typing import Any

from app.services import consent_gate, sharing_consent
from app.transcription import ledger


async def record_answers(artisan_id: str, answers: Sequence[Any], *, actor_id: str, client: Any) -> None:
    for answer in answers:
        if answer.purpose == ledger.CROSS_PORTAL_SHARING:
            await sharing_consent.record(
                artisan_id,
                granted=answer.state == ledger.GRANTED,
                basis=answer.basis,
                actor_id=actor_id,
                client=client,
            )
            continue
        await consent_gate.record_artisan_consent(
            artisan_id,
            state=answer.state,
            basis=answer.basis,
            actor_id=actor_id,
            purpose=answer.purpose,
            client=client,
        )


async def create_with_answers(
    client: Any, data: dict[str, Any], answers: Sequence[Any] | None, *, actor_id: str, include: Any
) -> Any:
    if not answers:
        return await client.artisan.create(data=data, include=include)
    async with client.tx() as tx:
        created = await tx.artisan.create(data=data, include=include)
        await record_answers(created.id, answers, actor_id=actor_id, client=tx)
    return created

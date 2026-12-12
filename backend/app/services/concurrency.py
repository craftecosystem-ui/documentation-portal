import asyncio
from collections.abc import Coroutine, Sequence
from typing import Any, overload

from app.core.config import get_settings


def pool_width() -> int:
    return max(1, get_settings().database_connection_limit)


@overload
async def gather_reads[T1](
    c1: Coroutine[Any, Any, T1], /, *, limit: int | None = None
) -> tuple[T1]: ...
@overload
async def gather_reads[T1, T2](
    c1: Coroutine[Any, Any, T1], c2: Coroutine[Any, Any, T2], /, *, limit: int | None = None
) -> tuple[T1, T2]: ...
@overload
async def gather_reads[T1, T2, T3](
    c1: Coroutine[Any, Any, T1],
    c2: Coroutine[Any, Any, T2],
    c3: Coroutine[Any, Any, T3],
    /,
    *,
    limit: int | None = None,
) -> tuple[T1, T2, T3]: ...
@overload
async def gather_reads[T1, T2, T3, T4](
    c1: Coroutine[Any, Any, T1],
    c2: Coroutine[Any, Any, T2],
    c3: Coroutine[Any, Any, T3],
    c4: Coroutine[Any, Any, T4],
    /,
    *,
    limit: int | None = None,
) -> tuple[T1, T2, T3, T4]: ...
@overload
async def gather_reads[T1, T2, T3, T4, T5](
    c1: Coroutine[Any, Any, T1],
    c2: Coroutine[Any, Any, T2],
    c3: Coroutine[Any, Any, T3],
    c4: Coroutine[Any, Any, T4],
    c5: Coroutine[Any, Any, T5],
    /,
    *,
    limit: int | None = None,
) -> tuple[T1, T2, T3, T4, T5]: ...
@overload
async def gather_reads[T1, T2, T3, T4, T5, T6](
    c1: Coroutine[Any, Any, T1],
    c2: Coroutine[Any, Any, T2],
    c3: Coroutine[Any, Any, T3],
    c4: Coroutine[Any, Any, T4],
    c5: Coroutine[Any, Any, T5],
    c6: Coroutine[Any, Any, T6],
    /,
    *,
    limit: int | None = None,
) -> tuple[T1, T2, T3, T4, T5, T6]: ...
@overload
async def gather_reads[T1, T2, T3, T4, T5, T6, T7](
    c1: Coroutine[Any, Any, T1],
    c2: Coroutine[Any, Any, T2],
    c3: Coroutine[Any, Any, T3],
    c4: Coroutine[Any, Any, T4],
    c5: Coroutine[Any, Any, T5],
    c6: Coroutine[Any, Any, T6],
    c7: Coroutine[Any, Any, T7],
    /,
    *,
    limit: int | None = None,
) -> tuple[T1, T2, T3, T4, T5, T6, T7]: ...
@overload
async def gather_reads[T1, T2, T3, T4, T5, T6, T7, T8](
    c1: Coroutine[Any, Any, T1],
    c2: Coroutine[Any, Any, T2],
    c3: Coroutine[Any, Any, T3],
    c4: Coroutine[Any, Any, T4],
    c5: Coroutine[Any, Any, T5],
    c6: Coroutine[Any, Any, T6],
    c7: Coroutine[Any, Any, T7],
    c8: Coroutine[Any, Any, T8],
    /,
    *,
    limit: int | None = None,
) -> tuple[T1, T2, T3, T4, T5, T6, T7, T8]: ...
@overload
async def gather_reads[T1, T2, T3, T4, T5, T6, T7, T8, T9](
    c1: Coroutine[Any, Any, T1],
    c2: Coroutine[Any, Any, T2],
    c3: Coroutine[Any, Any, T3],
    c4: Coroutine[Any, Any, T4],
    c5: Coroutine[Any, Any, T5],
    c6: Coroutine[Any, Any, T6],
    c7: Coroutine[Any, Any, T7],
    c8: Coroutine[Any, Any, T8],
    c9: Coroutine[Any, Any, T9],
    /,
    *,
    limit: int | None = None,
) -> tuple[T1, T2, T3, T4, T5, T6, T7, T8, T9]: ...
@overload
async def gather_reads[T1, T2, T3, T4, T5, T6, T7, T8, T9, T10](
    c1: Coroutine[Any, Any, T1],
    c2: Coroutine[Any, Any, T2],
    c3: Coroutine[Any, Any, T3],
    c4: Coroutine[Any, Any, T4],
    c5: Coroutine[Any, Any, T5],
    c6: Coroutine[Any, Any, T6],
    c7: Coroutine[Any, Any, T7],
    c8: Coroutine[Any, Any, T8],
    c9: Coroutine[Any, Any, T9],
    c10: Coroutine[Any, Any, T10],
    /,
    *,
    limit: int | None = None,
) -> tuple[T1, T2, T3, T4, T5, T6, T7, T8, T9, T10]: ...
@overload
async def gather_reads[T1, T2, T3, T4, T5, T6, T7, T8, T9, T10, T11](
    c1: Coroutine[Any, Any, T1],
    c2: Coroutine[Any, Any, T2],
    c3: Coroutine[Any, Any, T3],
    c4: Coroutine[Any, Any, T4],
    c5: Coroutine[Any, Any, T5],
    c6: Coroutine[Any, Any, T6],
    c7: Coroutine[Any, Any, T7],
    c8: Coroutine[Any, Any, T8],
    c9: Coroutine[Any, Any, T9],
    c10: Coroutine[Any, Any, T10],
    c11: Coroutine[Any, Any, T11],
    /,
    *,
    limit: int | None = None,
) -> tuple[T1, T2, T3, T4, T5, T6, T7, T8, T9, T10, T11]: ...
@overload
async def gather_reads[T](*coros: Coroutine[Any, Any, T], limit: int | None = None) -> list[T]: ...
async def gather_reads(
    *coros: Coroutine[Any, Any, object], limit: int | None = None
) -> Sequence[object]:
    width = limit if limit is not None else pool_width()
    if width >= len(coros):
        return list(await asyncio.gather(*coros))

    semaphore = asyncio.Semaphore(width)

    async def run(coro: Coroutine[Any, Any, object]) -> object:
        async with semaphore:
            return await coro

    return list(await asyncio.gather(*(run(coro) for coro in coros)))

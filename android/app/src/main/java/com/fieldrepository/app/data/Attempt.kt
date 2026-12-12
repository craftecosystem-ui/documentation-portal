package com.fieldrepository.app.data

import kotlin.coroutines.cancellation.CancellationException

inline fun <R> attempt(block: () -> R): Result<R> = try {
    Result.success(block())
} catch (cancelled: CancellationException) {
    throw cancelled
} catch (failure: Throwable) {
    Result.failure(failure)
}

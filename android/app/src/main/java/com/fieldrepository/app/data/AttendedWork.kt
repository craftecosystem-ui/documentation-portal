package com.fieldrepository.app.data

import android.app.ActivityManager
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.util.concurrent.atomic.AtomicBoolean

const val ATTENTION_POLL_MS = 1_000L
const val UNATTENDED_POLLS = 4

fun processAttended(): Boolean {
    val state = ActivityManager.RunningAppProcessInfo()
    ActivityManager.getMyMemoryState(state)
    return state.importance < ActivityManager.RunningAppProcessInfo.IMPORTANCE_CACHED
}

suspend fun awaitAttended(): Boolean {
    repeat(UNATTENDED_POLLS) {
        if (processAttended()) return true
        delay(ATTENTION_POLL_MS)
    }
    return processAttended()
}

suspend fun <T> whileAttended(handOff: () -> Unit = {}, block: suspend () -> T): T? {
    val leftAlone = AtomicBoolean(false)
    return try {
        coroutineScope {
            val work = async { block() }
            val watch = launch {
                var away = 0
                while (away < UNATTENDED_POLLS) {
                    delay(ATTENTION_POLL_MS)
                    away = if (processAttended()) 0 else away + 1
                }
                leftAlone.set(true)
                work.cancel(CancellationException("Nothing keeps the app running, so its job carries on."))
            }
            try {
                work.await()
            } finally {
                watch.cancel()
            }
        }
    } catch (stopped: CancellationException) {
        if (!leftAlone.get() || !currentCoroutineContext().isActive) throw stopped
        handOff()
        null
    }
}

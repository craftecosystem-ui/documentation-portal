package com.fieldrepository.app.data

import android.app.ActivityManager
import android.content.Context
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

fun processImportance(): Int {
    val state = ActivityManager.RunningAppProcessInfo()
    ActivityManager.getMyMemoryState(state)
    return state.importance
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
                    val importance = processImportance()
                    away = if (importance < ActivityManager.RunningAppProcessInfo.IMPORTANCE_CACHED) 0 else away + 1
                    BackgroundSync.log("screen pass poll: importance=$importance unattended=$away")
                }
                leftAlone.set(true)
                BackgroundSync.log("screen pass stopped: nothing keeps the app running, handing it to a job")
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

suspend fun <T> screenPass(context: Context, block: suspend () -> T): T? {
    val handOff = { BackgroundSync.requestSoon(context) }
    return try {
        whileAttended(handOff, block)
    } catch (stopped: CancellationException) {
        handOff()
        throw stopped
    }
}

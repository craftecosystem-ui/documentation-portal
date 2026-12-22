package com.fieldrepository.app.analytics

import android.content.Context
import android.os.SystemClock
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.fieldrepository.app.BuildConfig
import com.fieldrepository.app.data.AppScope
import com.fieldrepository.app.data.CLIENT_APP_NAME
import com.fieldrepository.app.data.TokenStore
import com.fieldrepository.app.data.attempt
import com.fieldrepository.app.questionnaire.data.ClientClock
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.time.Instant
import java.util.UUID
import com.fieldrepository.app.data.USAGE_CONSENT_REFUSED

object ScreenTracker {
    const val MIN_VIEW_MS: Long = 250
    const val MAX_VIEW_MS: Long = 30L * 60 * 1000
    private const val FLUSH_EVERY_MS: Long = 60_000
    private const val PERSIST_AFTER_MS: Long = 2_000
    private const val SIGNED_IN_BATCH = 100
    private const val SIGNED_OUT_BATCH = 10
    private const val BATCHES_PER_FLUSH = 5
    private const val WORK_NAME = "screen-events"
    private const val DIRECTORY = "analytics"

    enum class Delivery { SENT, NOTHING, HELD, RETRY }

    private class Visit(val key: Long, val screen: ScreenId, val owner: String?, var startedAt: Instant, var shownSince: Long?) {
        var shownMs: Long = 0
        var viewed: Boolean = false

        fun pause(now: Long) {
            shownSince?.let { shownMs += now - it }
            shownSince = null
        }

        fun resume(now: Long) {
            if (shownSince == null) shownSince = now
        }
    }

    private val lock = Any()
    private val visits = ArrayList<Visit>()
    private var nextKey = 0L
    private var foreground = false
    private var context: Context? = null
    private var tokens: TokenStore? = null
    private var store: ScreenEventStore? = null
    private var flushLoop: Job? = null
    private var persistSoon: Job? = null
    private var answered: Pair<String, String>? = null
    private val sending = Mutex()

    val lifecycle: DefaultLifecycleObserver = object : DefaultLifecycleObserver {
        override fun onStart(owner: LifecycleOwner) = foregrounded()

        override fun onStop(owner: LifecycleOwner) = backgrounded()
    }

    fun start(appContext: Context) {
        val app = appContext.applicationContext
        val created = synchronized(lock) {
            if (store != null) return
            context = app
            tokens = TokenStore(app)
            ScreenEventStore(app.filesDir.resolve(DIRECTORY)).also { store = it }
        }
        AppScope.io.launch { created.load() }
    }

    fun enter(screen: ScreenId): Long = synchronized(lock) {
        val now = SystemClock.elapsedRealtime()
        visits.lastOrNull()?.pause(now)
        val visit = Visit(++nextKey, screen, currentOwner(), wallClock(), if (foreground) now else null)
        visits.add(visit)
        visit.key
    }

    fun leave(key: Long) {
        synchronized(lock) {
            val index = visits.indexOfFirst { it.key == key }
            if (index < 0) return
            val now = SystemClock.elapsedRealtime()
            val visit = visits.removeAt(index)
            visit.pause(now)
            record(visit)
            if (index == visits.size && foreground) visits.lastOrNull()?.resume(now)
        }
    }

    fun currentScreen(): ScreenId? = synchronized(lock) { if (foreground) visits.lastOrNull()?.screen else null }

    fun action(action: ScreenAction) = actionOn(currentScreen(), action)

    fun actionOn(screen: ScreenId?, action: ScreenAction) {
        if (screen == null || action == ScreenAction.VIEW || action == ScreenAction.RESUME) return
        val events = store ?: return
        if (refused()) return
        events.add(
            StoredScreenEvent(
                id = UUID.randomUUID().toString(),
                screen = screen.wire,
                action = action.wire,
                at = wallClock().toString(),
                owner = currentOwner(),
            )
        )
        schedulePersist()
    }

    fun consentAnswered(state: String) {
        val owner = currentOwner() ?: return
        synchronized(lock) { answered = owner to state }
        if (state != USAGE_CONSENT_REFUSED) return
        val events = store ?: return
        AppScope.io.launch {
            events.load()
            events.forget(owner)
            events.persist()
        }
    }

    suspend fun flush(): Delivery = sending.withLock {
        val events = store ?: return@withLock Delivery.NOTHING
        val app = context ?: return@withLock Delivery.NOTHING
        events.load()
        if (refused()) {
            currentOwner()?.let { events.forget(it) }
            events.persist()
            return@withLock Delivery.NOTHING
        }
        var outcome = Delivery.NOTHING
        repeat(BATCHES_PER_FLUSH) {
            val owner = currentOwner()
            val batch = events.batch(owner, if (owner != null) SIGNED_IN_BATCH else SIGNED_OUT_BATCH)
            if (batch.isEmpty()) {
                events.persist()
                return@withLock outcome
            }
            val code = attempt {
                ScreenEventsClient.of(app).send(
                    ScreenEventBatchDto(client = CLIENT_APP_NAME, appVersion = BuildConfig.VERSION_NAME, events = batch.map { it.wire() })
                ).code()
            }.getOrNull()
            when {
                code == null || code >= 500 || code == 408 || code == 429 -> {
                    events.persist()
                    return@withLock Delivery.RETRY
                }
                code == 401 -> {
                    events.persist()
                    return@withLock Delivery.HELD
                }
                else -> {
                    events.remove(batch)
                    outcome = Delivery.SENT
                }
            }
        }
        events.persist()
        outcome
    }

    private fun foregrounded() {
        synchronized(lock) {
            if (foreground) return
            foreground = true
            val now = SystemClock.elapsedRealtime()
            val stamp = wallClock()
            visits.forEach {
                it.startedAt = stamp
                it.shownMs = 0
                it.shownSince = null
            }
            visits.lastOrNull()?.resume(now)
        }
        flushLoop?.cancel()
        flushLoop = AppScope.io.launch {
            while (isActive) {
                delay(FLUSH_EVERY_MS)
                if (flush() == Delivery.RETRY) scheduleDelivery()
            }
        }
    }

    private fun backgrounded() {
        synchronized(lock) {
            if (!foreground) return
            foreground = false
            val now = SystemClock.elapsedRealtime()
            visits.forEach {
                it.pause(now)
                record(it)
                it.shownMs = 0
            }
        }
        flushLoop?.cancel()
        flushLoop = null
        AppScope.io.launch {
            store?.persist()
            if (flush() == Delivery.RETRY || (store?.size() ?: 0) > 0) scheduleDelivery()
        }
    }

    private fun record(visit: Visit) {
        if (visit.shownMs < MIN_VIEW_MS) return
        val events = store ?: return
        if (refused()) return
        val action = if (visit.viewed) ScreenAction.RESUME else ScreenAction.VIEW
        visit.viewed = true
        events.add(
            StoredScreenEvent(
                id = UUID.randomUUID().toString(),
                screen = visit.screen.wire,
                action = action.wire,
                durationMs = visit.shownMs.coerceAtMost(MAX_VIEW_MS),
                at = visit.startedAt.toString(),
                owner = visit.owner,
            )
        )
        schedulePersist()
    }

    private fun schedulePersist() {
        if (persistSoon?.isActive == true) return
        persistSoon = AppScope.io.launch {
            delay(PERSIST_AFTER_MS)
            store?.persist()
        }
    }

    private fun scheduleDelivery() {
        val app = context ?: return
        val request = OneTimeWorkRequestBuilder<ScreenEventsWorker>()
            .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
            .build()
        val _ = attempt { WorkManager.getInstance(app).enqueueUniqueWork(WORK_NAME, ExistingWorkPolicy.KEEP, request) }
    }

    private fun currentOwner(): String? {
        val held = tokens ?: return null
        if (held.getToken().isNullOrBlank()) return null
        return held.getUser()?.id
    }

    private fun refused(): Boolean {
        val held = tokens ?: return false
        if (held.getToken().isNullOrBlank()) return false
        val user = held.getUser() ?: return false
        val state = synchronized(lock) { answered }?.takeIf { it.first == user.id }?.second ?: user.usageConsent
        return state == USAGE_CONSENT_REFUSED
    }

    private fun wallClock(): Instant = Instant.ofEpochMilli(System.currentTimeMillis() + ClientClock.offsetMs())
}

fun trackAction(action: ScreenAction) = ScreenTracker.action(action)

class ScreenEventsWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        ScreenTracker.start(applicationContext)
        return if (ScreenTracker.flush() == ScreenTracker.Delivery.RETRY) Result.retry() else Result.success()
    }
}

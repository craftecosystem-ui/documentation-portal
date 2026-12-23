package com.fieldrepository.app.data

import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.ComponentName
import android.content.Context
import android.os.Build
import android.util.Log
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.job
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong

object BackgroundSync {
    const val PERIODIC_JOB_ID = 0x5150_0001
    const val SOON_JOB_ID = 0x5150_0002
    const val TAG = "OutboxDrain"

    private val PERIOD_MS = TimeUnit.MINUTES.toMillis(15)
    private const val BACKOFF_MS = 30_000L

    internal val passes = ConcurrentHashMap<Int, Job>()
    internal val askedDuringPass = AtomicBoolean(false)
    internal val drainLock = Mutex()

    fun ensureScheduled(context: Context) {
        val _ = attempt {
            val scheduler = scheduler(context) ?: return
            if (scheduler.getPendingJob(PERIODIC_JOB_ID) != null) return
            val result = scheduler.schedule(
                JobInfo.Builder(PERIODIC_JOB_ID, component(context))
                    .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY)
                    .setPersisted(true)
                    .setPeriodic(PERIOD_MS)
                    .build()
            )
            log("periodic job scheduled: ${scheduled(result)}")
        }.onFailure { log("periodic job not scheduled: ${it.message}") }
    }

    fun cancelPeriodic(context: Context) {
        val _ = attempt {
            val scheduler = scheduler(context) ?: return
            if (scheduler.getPendingJob(PERIODIC_JOB_ID) == null) return
            scheduler.cancel(PERIODIC_JOB_ID)
            log("periodic job cancelled: nothing waits")
        }
    }

    fun requestSoon(context: Context) {
        val _ = attempt {
            val scheduler = scheduler(context) ?: return
            if (passes.containsKey(SOON_JOB_ID)) {
                askedDuringPass.set(true)
                log("soon job already running; it runs again when it ends")
                return
            }
            val result = scheduler.schedule(
                JobInfo.Builder(SOON_JOB_ID, component(context))
                    .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY)
                    .setPersisted(true)
                    .setBackoffCriteria(BACKOFF_MS, JobInfo.BACKOFF_POLICY_EXPONENTIAL)
                    .build()
            )
            log("soon job scheduled: ${scheduled(result)}")
        }.onFailure { log("soon job not scheduled: ${it.message}") }
    }

    private val lastDraftRequestAt = AtomicLong(0L)

    fun requestSoonFromDraftWrite(context: Context) {
        val now = android.os.SystemClock.elapsedRealtime()
        val online = attempt { ConnectivityObserver.isOnline(context) }.getOrDefault(false)
        if (!draftWriteShouldRequest(online, now, lastDraftRequestAt.get())) return
        lastDraftRequestAt.set(now)
        requestSoon(context)
    }

    fun log(message: String) {
        val _ = attempt { Log.i(TAG, message) }
    }

    private fun scheduled(result: Int) = if (result == JobScheduler.RESULT_SUCCESS) "yes" else "refused"

    private fun scheduler(context: Context): JobScheduler? =
        context.applicationContext.getSystemService(JobScheduler::class.java)

    private fun component(context: Context) =
        ComponentName(context.applicationContext, OutboxSyncJobService::class.java)
}

internal fun backgroundSyncShouldRetry(signedIn: Boolean, waitingAfterPass: Int, online: Boolean, askedDuringPass: Boolean = false): Boolean =
    signedIn && (askedDuringPass || (online && waitingAfterPass > 0))

abstract class DrainJobService : JobService() {

    protected abstract suspend fun drain(app: Context): Int?

    override fun onStartJob(params: JobParameters): Boolean {
        val app = applicationContext
        val id = params.jobId
        if (id == BackgroundSync.SOON_JOB_ID) BackgroundSync.askedDuringPass.set(false)
        BackgroundSync.log("job $id started, importance ${processImportance()}")
        val pass = AppScope.io.launch(start = CoroutineStart.LAZY) {
            val self = coroutineContext.job
            var retry = false
            var stopped = false
            var waiting: Int? = null
            val landedBefore = LandedUploads.count()
            try {
                if (BackgroundSync.drainLock.isLocked) BackgroundSync.log("job $id waits for the running pass")
                waiting = BackgroundSync.drainLock.withLock {
                    BackgroundSync.log("job $id pass began, importance ${processImportance()}")
                    drain(app)
                }
                if (waiting != null && waiting > 0) BackgroundSync.ensureScheduled(app)
                retry = backgroundSyncShouldRetry(
                    signedIn = waiting != null,
                    waitingAfterPass = waiting ?: 0,
                    online = ConnectivityObserver.isOnline(app),
                    askedDuringPass = id == BackgroundSync.SOON_JOB_ID && BackgroundSync.askedDuringPass.getAndSet(false),
                )
            } catch (e: CancellationException) {
                stopped = true
                throw e
            } catch (failed: Throwable) {
                BackgroundSync.log("job $id pass failed: ${failed.javaClass.simpleName}")
                retry = true
            } finally {
                BackgroundSync.passes.remove(id, self)
                val landed = LandedUploads.count() - landedBefore
                val again = (retry || stopped) && landed != 0L
                BackgroundSync.log("job $id pass ended: waiting=$waiting landed=$landed retry=$retry stopped=$stopped again=$again importance=${processImportance()}")
                if (!stopped) jobFinished(params, retry && !again)
                if (again) BackgroundSync.requestSoon(app)
            }
        }
        BackgroundSync.passes[id] = pass
        pass.start()
        return true
    }

    override fun onStopJob(params: JobParameters): Boolean {
        val reason = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) params.stopReason.toString() else "unknown"
        BackgroundSync.log("job ${params.jobId} stopped by the system, reason $reason")
        BackgroundSync.passes.remove(params.jobId)?.cancel()
        return true
    }
}

internal const val DRAFT_WRITE_REQUEST_INTERVAL_MS = 60_000L

internal fun draftWriteShouldRequest(online: Boolean, nowMs: Long, lastRequestMs: Long): Boolean =
    !online || lastRequestMs == 0L || nowMs - lastRequestMs >= DRAFT_WRITE_REQUEST_INTERVAL_MS

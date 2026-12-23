package com.fieldrepository.app.data

import com.fieldrepository.app.questionnaire.data.QuestionnaireSync
import android.content.Context
import android.os.Build
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkInfo
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.withContext
import java.io.File
import java.util.concurrent.TimeUnit

internal val outboxSyncMutex = Mutex()

class OutboxSyncWorker(appContext: Context, params: WorkerParameters) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val context = applicationContext
        val tokenStore = TokenStore(context)
        if (tokenStore.getToken().isNullOrBlank()) return Result.success()
        val startedWithoutJob = Build.VERSION.SDK_INT >= Build.VERSION_CODES.P && network == null
        if (startedWithoutJob && !awaitAttended()) return Result.retry()
        val repository = FieldRepository(ApiClient.create(tokenStore), tokenStore)
        val userId = tokenStore.getUser()?.id
        val pass: suspend () -> QuestionnaireSync.Outcome = {
            val _ = attempt { com.fieldrepository.app.transcript.portal.TranscriptPortal.repository(context)?.drain() }
            QuestionnaireSync.run(
                context,
                legacyDrain = {
                    val _ = attempt { repository.syncOutbox(context) }
                    val _ = attempt { com.fieldrepository.app.forms.FormsV2.get(context).sync() }
                },
                serverAnswering = { !ServerReachability.unreachable.value }
            )
        }
        val landedBefore = LandedUploads.count()
        val outcome = try {
            if (startedWithoutJob) (whileAttended { pass() } ?: return Result.retry()) else pass()
        } catch (cancelled: kotlinx.coroutines.CancellationException) {
            if (LandedUploads.count() != landedBefore) {
                withContext(NonCancellable + Dispatchers.IO) { val _ = attempt { enqueue(context, ExistingWorkPolicy.REPLACE) } }
            }
            throw cancelled
        } catch (failed: Exception) {
            return Result.retry()
        }
        val waits = waitsAfterPass(OfflineOutbox.all(context).replayableBy(userId).count { it.failure == null }, outcome)
        if (!waits) {
            val _ = attempt { WorkManager.getInstance(context).cancelUniqueWork(BACKSTOP_NAME) }
            return Result.success()
        }
        if (LandedUploads.count() == landedBefore) return Result.retry()
        withContext(Dispatchers.IO) { val _ = attempt { enqueue(context) } }
        return Result.success()
    }

    companion object {
        private const val UNIQUE_NAME = "outbox-sync"
        private const val BACKSTOP_NAME = "outbox-sync-backstop"
        private const val BACKSTOP_MINUTES = 15L

        internal fun waitsAfterPass(legacyWaiting: Int, outcome: QuestionnaireSync.Outcome): Boolean {
            val v2Waiting = if (outcome.v2Ran) outcome.v2Remaining.coerceAtLeast(0) else 1
            return legacyWaiting > 0 || v2Waiting > 0
        }

        fun schedule(context: Context) {
            val app = context.applicationContext
            AppScope.io.launch { val _ = attempt { enqueue(app) } }
        }

        private fun enqueue(context: Context, policy: ExistingWorkPolicy? = null) {
            val workManager = WorkManager.getInstance(context.applicationContext)
            val chain = workManager.getWorkInfosForUniqueWork(UNIQUE_NAME).get()
            val running = chain.any { it.state == WorkInfo.State.RUNNING }
            val queuedBehind = chain.any { it.state == WorkInfo.State.ENQUEUED || it.state == WorkInfo.State.BLOCKED }
            val connected = Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()
            val request = OneTimeWorkRequestBuilder<OutboxSyncWorker>()
                .setConstraints(connected)
                .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 1, TimeUnit.MINUTES)
                .build()
            workManager.enqueueUniqueWork(UNIQUE_NAME, policy ?: policyFor(running, queuedBehind), request)
            val backstop = PeriodicWorkRequestBuilder<OutboxSyncWorker>(BACKSTOP_MINUTES, TimeUnit.MINUTES)
                .setConstraints(connected)
                .build()
            workManager.enqueueUniquePeriodicWork(BACKSTOP_NAME, ExistingPeriodicWorkPolicy.KEEP, backstop)
        }

        internal fun policyFor(running: Boolean, queuedBehind: Boolean): ExistingWorkPolicy = when {
            !running -> ExistingWorkPolicy.REPLACE
            queuedBehind -> ExistingWorkPolicy.KEEP
            else -> ExistingWorkPolicy.APPEND_OR_REPLACE
        }

        fun readCacheDir(context: Context): File = File(context.noBackupFilesDir, "http-read-cache")
    }
}

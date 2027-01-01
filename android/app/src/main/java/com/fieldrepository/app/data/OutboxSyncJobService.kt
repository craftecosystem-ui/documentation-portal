package com.fieldrepository.app.data

import android.content.Context
import androidx.work.WorkManager
import com.fieldrepository.app.questionnaire.data.QuestionnaireSync
import kotlinx.coroutines.sync.Mutex

internal val outboxSyncMutex = Mutex()

class OutboxSyncJobService : DrainJobService() {

    override suspend fun drain(app: Context): Int? = drainOutbox(app)

    companion object {
        suspend fun drainOutbox(app: Context): Int? {
            val tokenStore = TokenStore(app)
            if (tokenStore.getToken().isNullOrBlank()) return null
            val repository = FieldRepository(ApiClient.create(tokenStore), tokenStore)
            val userId = tokenStore.getUser()?.id
            val _ = attempt { com.fieldrepository.app.transcript.portal.TranscriptPortal.repository(app)?.drain() }
            val outcome = QuestionnaireSync.run(
                app,
                legacyDrain = {
                    val _ = attempt { repository.syncOutbox(app) }
                    val _ = attempt { com.fieldrepository.app.forms.FormsV2.get(app).sync() }
                },
                serverAnswering = { !ServerReachability.unreachable.value }
            )
            val waits = waitsAfterPass(OfflineOutbox.all(app).replayableBy(userId).count { it.failure == null }, outcome)
            if (!waits) BackgroundSync.cancelPeriodic(app)
            return if (waits) 1 else 0
        }

        private val RETIRED_WORK = listOf("outbox-sync", "outbox-sync-backstop")

        internal fun waitsAfterPass(legacyWaiting: Int, outcome: QuestionnaireSync.Outcome): Boolean {
            val v2Waiting = if (outcome.v2Ran) outcome.v2Remaining.coerceAtLeast(0) else 1
            return legacyWaiting > 0 || v2Waiting > 0
        }

        fun retireWorkManagerDrain(context: Context) {
            val _ = attempt {
                val workManager = WorkManager.getInstance(context.applicationContext)
                RETIRED_WORK.forEach { workManager.cancelUniqueWork(it) }
            }
        }
    }
}

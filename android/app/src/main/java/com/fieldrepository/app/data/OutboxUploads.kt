package com.fieldrepository.app.data

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.ForegroundInfo
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.fieldrepository.app.R
import com.fieldrepository.app.explorer.data.ExplorerBytes
import java.io.File
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

@Serializable
data class OutboxFile(val name: String, val bytes: Long, val saved: Boolean = false)

@Serializable
data class OutboxSeen(val owner: String, val files: Map<String, OutboxFile> = emptyMap())

fun outboxSeen(before: Map<String, OutboxFile>, waiting: Map<String, OutboxFile>, held: Set<String>): Map<String, OutboxFile> =
    before.filter { (path, file) -> file.saved || path in waiting || path in held } + waiting.filterKeys { it !in before }

data class OutboxTally(
    val saved: Int,
    val total: Int,
    val sentBytes: Long,
    val totalBytes: Long,
    val held: List<String>,
) {
    val waiting: Int get() = total - saved - held.size
    val fraction: Float get() = if (totalBytes <= 0) 0f else (sentBytes.toDouble() / totalBytes).toFloat().coerceIn(0f, 1f)
}

fun outboxTally(
    seen: Map<String, OutboxFile>,
    waiting: Set<String>,
    held: Set<String>,
    sent: Map<String, Long>,
): OutboxTally {
    val moved = seen.filter { (path, file) -> file.saved || path !in held }
    return OutboxTally(
        saved = moved.count { it.value.saved },
        total = seen.size,
        sentBytes = moved.entries.sumOf { (path, file) -> if (!file.saved && path in waiting) (sent[path] ?: 0L).coerceIn(0L, file.bytes) else file.bytes },
        totalBytes = moved.values.sumOf { it.bytes },
        held = seen.filter { (path, file) -> !file.saved && path in held }.values.map { it.name },
    )
}

object OutboxUploadText {
    const val channel = "Uploads"
    const val uploading = "Uploading"
    const val waiting = "Goes on by itself when there is a connection."
    const val openToSeeWhy = "Open the app to see why."
    const val goesOn = "You can leave this page or close the app. It goes on by itself."

    fun saved(tally: OutboxTally): String = "${tally.saved} of ${tally.total} saved"

    fun moved(tally: OutboxTally): String = "${ExplorerBytes.format(tally.sentBytes)} of ${ExplorerBytes.format(tally.totalBytes)}"

    fun title(tally: OutboxTally): String = if (tally.total == 1) uploading else saved(tally)

    fun progress(tally: OutboxTally): String = if (tally.total == 1) moved(tally) else saved(tally)

    fun ended(tally: OutboxTally): String =
        if (tally.held.isEmpty()) "${countNoun(tally.saved, "file")} saved" else saved(tally)

    fun held(names: List<String>): String? = when {
        names.isEmpty() -> null
        names.size == 1 -> "${names.single()} wasn't saved."
        else -> "${names.size} files weren't saved."
    }

    fun noRoom(missing: Long): String =
        "This device is too full to keep the files until they are sent. Free ${ExplorerBytes.format(missing)}, then try again."
}

class PhoneTooFull(missing: Long) : IOException(OutboxUploadText.noRoom(missing))

object OutboxUploads {
    private const val WORK = "outbox-uploads"
    private const val KEEP_FREE_BYTES = 200L * 1024 * 1024
    private const val FAST_POLL_MS = 1_000L

    private val json = Json { ignoreUnknownKeys = true }
    private val lock = Mutex()
    private val sent = ConcurrentHashMap<String, Long>()
    private val state = MutableStateFlow<OutboxTally?>(null)
    private val landed = MutableStateFlow(0)

    val now: StateFlow<OutboxTally?> = state.asStateFlow()
    val savedSoFar: StateFlow<Int> = landed.asStateFlow()

    @Volatile
    internal var running = false

    @Volatile
    private var shownFor: String? = null

    fun sent(path: String, bytes: Long) {
        sent[path] = bytes
    }

    fun requireRoom(context: Context, bytes: Long) {
        val missing = bytes + KEEP_FREE_BYTES - context.filesDir.usableSpace
        if (missing > 0) throw PhoneTooFull(missing)
    }

    private fun seenFile(context: Context) = File(context.filesDir, "outbox-uploads.json")

    private fun readSeen(context: Context): OutboxSeen? =
        attempt { json.decodeFromString<OutboxSeen>(seenFile(context).readText()) }.getOrNull()

    private fun writeSeen(context: Context, seen: OutboxSeen) {
        val _ = attempt { seenFile(context).writeText(json.encodeToString(seen)) }
    }

    private fun signedIn(context: Context): String? = TokenStore(context).getUser()?.id

    suspend fun saved(context: Context, path: String) = withContext(Dispatchers.IO) {
        lock.withLock {
            val app = context.applicationContext
            val seen = readSeen(app) ?: return@withLock
            val file = seen.files[path] ?: return@withLock
            writeSeen(app, seen.copy(files = seen.files + (path to file.copy(saved = true))))
        }
    }

    suspend fun refresh(context: Context): Set<String> = withContext(Dispatchers.IO) {
        lock.withLock {
            val app = context.applicationContext
            val owner = signedIn(app)
            if (owner != shownFor) {
                shownFor = owner
                state.value = null
            }
            if (owner == null) return@withLock emptySet()
            val mine = OfflineOutbox.all(app).filter { it.ownerUserId == null || it.ownerUserId == owner }
            val (failed, going) = mine.partition { it.failure != null }
            fun List<PendingEntry>.files() = flatMap { entry ->
                entry.media.filterIndexed { index, _ -> index !in entry.uploadedMedia }
            }
            val waiting = going.files().associate { it.localPath to OutboxFile(it.originalFilename, File(it.localPath).length()) }
            val held = failed.files().map { it.localPath }.toSet()
            val before = readSeen(app)?.takeIf { it.owner == owner }?.files.orEmpty()
            val seen = outboxSeen(before, waiting, held)
            if (seen != before) writeSeen(app, OutboxSeen(owner, seen))
            if (seen.isNotEmpty()) {
                val tally = outboxTally(seen, waiting.keys, held, sent)
                val savedBefore = state.value?.takeIf { it.waiting > 0 }?.saved ?: 0
                if (tally.saved > savedBefore && state.value != tally) landed.value += tally.saved - savedBefore
                state.value = tally
            } else if (before.isNotEmpty()) {
                state.value = null
            }
            waiting.keys
        }
    }

    suspend fun finish(context: Context): OutboxTally? = withContext(Dispatchers.IO) {
        lock.withLock {
            if (signedIn(context) == null) return@withLock null
            val ended = state.value.takeIf { seenFile(context).delete() }
            sent.clear()
            ended?.takeIf { it.total > 0 }
        }
    }

    fun start(context: Context) {
        val request = OneTimeWorkRequestBuilder<OutboxUploadWorker>()
            .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
            .setBackoffCriteria(BackoffPolicy.LINEAR, 30, TimeUnit.SECONDS)
            .build()
        val _ = attempt {
            WorkManager.getInstance(context.applicationContext)
                .enqueueUniqueWork(WORK, if (running) ExistingWorkPolicy.APPEND_OR_REPLACE else ExistingWorkPolicy.REPLACE, request)
        }
    }

    suspend fun startIfWaiting(context: Context) {
        if (refresh(context).isNotEmpty()) start(context) else finish(context)
    }

    suspend fun watch(context: Context) {
        while (true) {
            val _ = attempt { refresh(context) }
            delay(if (state.value == null) FAST_POLL_MS * 3 else FAST_POLL_MS)
        }
    }
}

class OutboxUploadWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    private val app = context.applicationContext

    override suspend fun doWork(): Result {
        var waiting = OutboxUploads.refresh(app)
        if (waiting.isEmpty()) return ended()
        OutboxUploads.running = true
        try {
            val _ = attempt { setForeground(getForegroundInfo()) }
            coroutineScope {
                val watch = launch {
                    while (true) {
                        delay(1_000)
                        val _ = attempt {
                            OutboxUploads.refresh(app)
                            redraw()
                        }
                    }
                }
                try {
                    do {
                        val before = waiting
                        BackgroundSync.drainLock.withLock { OutboxSyncJobService.drainOutbox(app) }
                        waiting = OutboxUploads.refresh(app)
                    } while (waiting.isNotEmpty() && waiting != before)
                } finally {
                    watch.cancel()
                }
            }
        } finally {
            OutboxUploads.running = false
            NotificationManagerCompat.from(app).cancel(RUNNING_ID)
        }
        if (waiting.isNotEmpty()) return Result.retry()
        return ended()
    }

    private suspend fun ended(): Result {
        OutboxUploads.finish(app)?.let(::announce)
        return Result.success()
    }

    override suspend fun getForegroundInfo(): ForegroundInfo {
        val notification = running(OutboxUploads.now.value)
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ForegroundInfo(RUNNING_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        } else {
            ForegroundInfo(RUNNING_ID, notification)
        }
    }

    @android.annotation.SuppressLint("MissingPermission")
    private fun redraw() {
        if (!LocalAlerts.permitted(app)) return
        NotificationManagerCompat.from(app).notify(RUNNING_ID, running(OutboxUploads.now.value))
    }

    private fun running(tally: OutboxTally?): Notification = builder()
        .setContentTitle(OutboxUploadText.uploading)
        .setContentText(tally?.let(OutboxUploadText::progress))
        .setProgress(1000, ((tally?.fraction ?: 0f) * 1000).toInt(), tally == null)
        .setOngoing(true)
        .setTimeoutAfter(LEFT_ALONE_MS)
        .setCategory(NotificationCompat.CATEGORY_PROGRESS)
        .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
        .build()

    @android.annotation.SuppressLint("MissingPermission")
    private fun announce(tally: OutboxTally) {
        if (!LocalAlerts.permitted(app)) return
        val _ = attempt {
            NotificationManagerCompat.from(app).notify(
                ENDED_ID,
                builder()
                    .setContentTitle(OutboxUploadText.ended(tally))
                    .setContentText(OutboxUploadText.held(tally.held)?.let { "$it ${OutboxUploadText.openToSeeWhy}" })
                    .setAutoCancel(true)
                    .build(),
            )
        }
    }

    private fun builder(): NotificationCompat.Builder {
        app.getSystemService(NotificationManager::class.java)?.createNotificationChannel(
            NotificationChannel(CHANNEL, OutboxUploadText.channel, NotificationManager.IMPORTANCE_LOW).apply { setShowBadge(false) },
        )
        val open = app.packageManager.getLaunchIntentForPackage(app.packageName)
            ?.addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP)
            ?.let { PendingIntent.getActivity(app, RUNNING_ID, it, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE) }
        return NotificationCompat.Builder(app, CHANNEL)
            .setSmallIcon(R.drawable.ic_stat_notification)
            .setContentIntent(open)
            .setOnlyAlertOnce(true)
            .setSilent(true)
    }

    private companion object {
        const val CHANNEL = "uploads"
        const val RUNNING_ID = 0x4F_0001
        const val ENDED_ID = 0x4F_0002
        const val LEFT_ALONE_MS = 60_000L
    }
}

package com.fieldrepository.app.speech

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.os.Build
import android.os.SystemClock
import androidx.compose.runtime.mutableStateMapOf
import com.fieldrepository.app.BuildConfig
import com.fieldrepository.app.analytics.CountedCalls
import com.fieldrepository.app.data.ApiClient
import com.fieldrepository.app.data.AppScope
import com.fieldrepository.app.data.ConnectivityObserver
import com.fieldrepository.app.data.TokenStore
import com.fieldrepository.app.data.attempt
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.OkHttpClient
import java.io.File
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

enum class SpeechPackStage { LOOKING, ABSENT, FETCHING, CHECKING, READY }

data class SpeechPackStatus(
    val stage: SpeechPackStage = SpeechPackStage.LOOKING,
    val moved: Long = 0L,
    val total: Long = 0L,
    val problem: String? = null,
    val waiting: Boolean = false,
    val lost: Boolean = false,
    val refusedAccount: String? = null,
)

object SpeechShelf {
    private const val PROGRESS_STEP_MILLIS = 250L

    private const val STANDSTILL_MILLIS = 15_000L

    private const val LINE_LOOK_MILLIS = 30_000L

    private val movedAt = ConcurrentHashMap<String, Long>()

    private val statuses = mutableStateMapOf<String, SpeechPackStatus>()

    private val refused = mutableStateMapOf<String, Boolean>()

    private val jobs = ConcurrentHashMap<String, Job>()

    private val nudges = ConcurrentHashMap<String, Channel<Unit>>()

    @Volatile private var looked = false

    val languages: List<SpeechLanguage> by lazy {
        if (speechEngineRunsOn(Build.SUPPORTED_ABIS.toList(), BuildConfig.SPEECH_TRY_OUT)) {
            speechLanguagesOffered(BuildConfig.SPEECH_TRY_OUT)
        } else {
            emptyList()
        }
    }

    val packs: List<SpeechPack> by lazy { SPEECH_PACKS.filter { pack -> languages.any { it.packId == pack.id } } }

    fun languagesOf(pack: SpeechPack): List<SpeechLanguage> = languages.filter { it.packId == pack.id }

    fun status(pack: SpeechPack): SpeechPackStatus = statuses[pack.id] ?: SpeechPackStatus()

    fun serves(tag: String): Boolean = installedFor(tag) != null

    fun hasRefused(tag: String): Boolean = refused[tag] == true

    fun place(context: Context, tag: String, online: Boolean): SpeechPackPlace {
        val language = languages.firstOrNull { it.tag == tag } ?: return SpeechPackPlace.ABSENT
        return speechPackPlace(serves(tag), online, SpeechChoice.phoneFirst(context, language), stopped = hasRefused(tag))
    }

    fun readyTags(): Set<String> = languages.map { it.tag }.filter { serves(it) }.toSet()

    internal fun refuse(tag: String) {
        refused[tag] = true
    }

    internal fun answered(tag: String) {
        refused.remove(tag)
    }

    internal fun store(context: Context) = SpeechPackStore(File(context.applicationContext.noBackupFilesDir, "speech-packs"))

    internal fun installedFor(tag: String): Pair<SpeechLanguage, SpeechPack>? {
        val language = languages.firstOrNull { it.tag == tag } ?: return null
        val pack = packs.first { it.id == language.packId }
        return if (status(pack).stage == SpeechPackStage.READY) language to pack else null
    }

    fun look(context: Context) {
        if (looked) return
        looked = true
        val app = context.applicationContext
        val store = store(app)
        AppScope.io.launch {
            store.removeAllBut(packs)
            packs.forEach { pack ->
                val stage = if (store.installed(pack)) SpeechPackStage.READY else SpeechPackStage.ABSENT
                if (jobs[pack.id]?.isCompleted != false) {
                    statuses[pack.id] = SpeechPackStatus(stage, store.keptBytes(pack), pack.packedBytes)
                    if (stage == SpeechPackStage.READY) store.want(pack, false)
                    if (store.wanted(pack)) install(app, pack)
                }
            }
        }
    }

    @Synchronized
    fun install(context: Context, pack: SpeechPack) {
        if (jobs[pack.id]?.isCompleted == false) return
        val app = context.applicationContext
        val store = store(app)
        statuses[pack.id] = SpeechPackStatus(SpeechPackStage.FETCHING, store.keptBytes(pack), pack.packedBytes)
        jobs[pack.id] = AppScope.io.launch {
            val work = coroutineContext
            statuses[pack.id] = try {
                store.spaceProblem(pack)?.let { throw SpeechPackProblem(it) }
                store.prepare(pack)
                store.want(pack, true)
                val watch = launch { sayWhenItStandsStill(pack) }
                try {
                    fetchThroughLosses(line(app, pack), { store.keptBytes(pack) }) { fetch(app, store, pack) }
                } finally {
                    watch.cancelAndJoin()
                }
                progress(pack, SpeechPackStage.CHECKING, pack.bytes).let { report ->
                    store.unpack(pack) { moved ->
                        work.ensureActive()
                        report(moved)
                    }
                }
                languagesOf(pack).forEach { refused.remove(it.tag) }
                store.want(pack, false)
                SpeechPackStatus(SpeechPackStage.READY)
            } catch (stopped: CancellationException) {
                throw stopped
            } catch (failure: Exception) {
                store.want(pack, false)
                SpeechPackStatus(
                    SpeechPackStage.ABSENT, store.keptBytes(pack), pack.packedBytes, speechPackProblem(failure),
                    refusedAccount = if (speechRefusedForGood(failure)) SpeechKept.account(app) else null,
                )
            }
        }
    }

    private suspend fun sayWhenItStandsStill(pack: SpeechPack) {
        movedAt[pack.id] = SystemClock.elapsedRealtime()
        while (true) {
            delay(1_000)
            val still = SystemClock.elapsedRealtime() - (movedAt[pack.id] ?: 0L) >= STANDSTILL_MILLIS
            val now = status(pack)
            if (now.stage == SpeechPackStage.FETCHING && now.waiting != still) statuses[pack.id] = now.copy(waiting = still)
        }
    }

    fun resume(pack: SpeechPack) {
        val _ = nudge(pack).trySend(Unit)
    }

    private fun nudge(pack: SpeechPack) = nudges.computeIfAbsent(pack.id) { Channel(Channel.CONFLATED) }

    private fun line(app: Context, pack: SpeechPack) = object : SpeechLine {
        private val called = nudge(pack)

        override fun online() = ConnectivityObserver.isOnline(app)

        override fun lost() {
            val _ = called.tryReceive()
            statuses[pack.id] = status(pack).copy(moved = store(app).keptBytes(pack), lost = true)
        }

        override suspend fun pause(millis: Long) {
            val _ = withTimeoutOrNull(millis) { called.receive() }
        }

        override suspend fun untilOnline() {
            val manager = app.getSystemService(ConnectivityManager::class.java)
            val usable = object : ConnectivityManager.NetworkCallback() {
                override fun onCapabilitiesChanged(network: Network, capabilities: NetworkCapabilities) {
                    if (capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)) resume(pack)
                }
            }
            val following = attempt { checkNotNull(manager).registerDefaultNetworkCallback(usable) }
            try {
                while (withTimeoutOrNull(LINE_LOOK_MILLIS) { called.receive() } == null) {
                    if (online()) return
                }
            } finally {
                if (following.isSuccess) { val _ = attempt { manager?.unregisterNetworkCallback(usable) } }
            }
        }
    }

    private suspend fun fetch(app: Context, store: SpeechPackStore, pack: SpeechPack) {
        val calls = signedInClient(app)
        val report = progress(pack, SpeechPackStage.FETCHING, pack.packedBytes)
        var before = 0L
        pack.files.forEach { file ->
            val url = speechFileUrl(BuildConfig.DEFAULT_API_BASE_URL, pack, file)
            fetchSpeechFile(calls, url, file, store.part(pack, file)) { report(before + it) }
            before += file.packedBytes
        }
    }

    private fun signedInClient(app: Context): OkHttpClient =
        (ApiClient.retrofit(TokenStore(app)).callFactory() as CountedCalls).client.newBuilder()
            .readTimeout(60, TimeUnit.SECONDS)
            .callTimeout(0, TimeUnit.SECONDS)
            .build()

    private fun progress(pack: SpeechPack, stage: SpeechPackStage, total: Long): (Long) -> Unit {
        var last = 0L
        return { moved ->
            val now = SystemClock.elapsedRealtime()
            movedAt[pack.id] = now
            if (now - last >= PROGRESS_STEP_MILLIS) {
                last = now
                statuses[pack.id] = SpeechPackStatus(stage, moved, total)
            }
        }
    }

    fun stop(context: Context, pack: SpeechPack, keepWhatArrived: Boolean) {
        AppScope.io.launch {
            jobs[pack.id]?.cancelAndJoin()
            val store = store(context)
            store.want(pack, false)
            if (!keepWhatArrived) {
                store.dropParts(pack)
                store.remove(pack)
            }
            val stage = if (store.installed(pack)) SpeechPackStage.READY else SpeechPackStage.ABSENT
            statuses[pack.id] = SpeechPackStatus(stage, store.keptBytes(pack), pack.packedBytes)
        }
    }

    fun remove(context: Context, pack: SpeechPack) {
        statuses[pack.id] = SpeechPackStatus(SpeechPackStage.ABSENT, 0L, pack.packedBytes)
        AppScope.io.launch { val _ = attempt { store(context).remove(pack) } }
    }
}

internal fun speechRefusedForGood(failure: Exception): Boolean = (failure as? SpeechPackProblem)?.forThisAccount == true

internal fun speechPackProblem(failure: Exception): String = when {
    failure is SpeechPackProblem -> failure.message.orEmpty()
    outOfRoom(failure) -> "This phone ran out of room. Free some space and try again."
    failure is IOException -> "The connection dropped. What has arrived is kept."
    else -> "The speech pack could not be installed. Try again."
}

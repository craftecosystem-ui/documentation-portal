package com.fieldrepository.app.speech

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import com.craftecosystem.speech.SpeechEngine
import com.craftecosystem.speech.SpeechSettings
import com.craftecosystem.speech.SpeechUpdate
import com.craftecosystem.speech.SpokenWord
import com.craftecosystem.speech.spokenText
import com.fieldrepository.app.data.attempt
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

private const val LONGEST_DICTATION_MILLIS = 4 * 60 * 1000L

private const val BLOCK_SAMPLES = 1_600

const val SPEECH_LONGEST_REACHED: String =
    "That was the longest one dictation can be, and it is written down. Tap the microphone to go on."

const val SPEECH_NOTHING_RECORDED: String = "Nothing was recorded. Tap the microphone and speak."

data class SpeechUnheard(val recording: File?, val engineStopped: Boolean, val toCheck: String? = null)

@Stable
class SpeechSession internal constructor(
    private val context: Context,
    private val scope: CoroutineScope,
    private val recorder: SpeechSource = SpeechRecorder(),
    private val longestMillis: Long = LONGEST_DICTATION_MILLIS,
) {
    private val account = SpeechKept.account(context)

    private var job: Job? = null

    private var tape: SpeechTape? = null

    private var reachedTheLimit = false

    var unheard by mutableStateOf<SpeechUnheard?>(null)
        private set

    fun start(
        tag: String,
        onPartial: (String) -> Unit,
        onWriting: () -> Unit,
        onEnd: () -> Unit,
        onText: (String) -> Unit,
        onProblem: (String) -> Unit,
    ) {
        cancel()
        val installed = SpeechShelf.installedFor(tag)
        val problem = if (installed == null) "There is no speech pack for this language on this phone." else recorder.start()
        if (installed == null || problem != null) {
            onEnd()
            onProblem(problem.orEmpty())
            return
        }
        val (language, pack) = installed
        val running = account?.let { SpeechKept.begin(context, it) }
        tape = running
        job = scope.launch {
            val heard = listen(language, pack, running, onPartial, onWriting)
            tape = null
            onPartial("")
            val recording = if (account == null || running == null) {
                null
            } else if (heard is SpeechHeard.NothingUnderstood || heard is SpeechHeard.Words && heard.toCheck) {
                SpeechKept.finish(context, account, running)
            } else {
                SpeechKept.discard(account, running)
                null
            }
            when (heard) {
                is SpeechHeard.Words -> {
                    onEnd()
                    onText(heard.text)
                    if (heard.toCheck) unheard = SpeechUnheard(recording, engineStopped = false, toCheck = heard.text)
                    if (reachedTheLimit) onProblem(SPEECH_LONGEST_REACHED)
                }

                is SpeechHeard.NothingUnderstood -> {
                    if (heard.failure != null) SpeechShelf.refuse(tag)
                    unheard = SpeechUnheard(recording, engineStopped = heard.failure != null)
                    onEnd()
                }

                SpeechHeard.NothingRecorded -> {
                    onEnd()
                    onProblem(SPEECH_NOTHING_RECORDED)
                }
            }
        }
    }

    fun stop() = recorder.requestStop()

    fun cancel() {
        val ending = job
        val left = tape
        job = null
        tape = null
        ending?.cancel()
        recorder.close()
        if (account != null && left != null) SpeechKept.leave(context, account, left, ending)
    }

    suspend fun keep(sound: FloatArray, engineStopped: Boolean) {
        val recording = account?.let { owner ->
            val whole = SpeechKept.begin(context, owner)
            withContext(Dispatchers.IO) { whole.write(sound) }
            SpeechKept.finish(context, owner, whole)
        }
        unheard = SpeechUnheard(recording, engineStopped)
    }

    fun closeUnheard() {
        unheard = null
    }

    fun deleteUnheard() {
        val recording = unheard?.recording
        if (account != null && recording != null) SpeechKept.delete(context, account, recording)
        unheard = null
    }

    private suspend fun listen(
        language: SpeechLanguage,
        pack: SpeechPack,
        running: SpeechTape?,
        onPartial: (String) -> Unit,
        onWriting: () -> Unit,
    ): SpeechHeard = coroutineScope {
        val blocks = Channel<FloatArray>(Channel.UNLIMITED)
        val kept = mutableListOf<FloatArray>()
        val capture = launch(Dispatchers.IO) {
            try {
                recorder.read(longestMillis, BLOCK_SAMPLES) { block ->
                    kept += block
                    val _ = blocks.trySend(block)
                    running?.write(block)
                }
            } finally {
                val _ = blocks.close()
                if (isActive) recorder.close()
            }
            withContext(Dispatchers.Main) { onWriting() }
        }
        withContext(Dispatchers.Default) {
            val opened = attempt {
                val folder = SpeechShelf.store(context).folder(pack)
                SpeechEngine(File(folder, pack.model.name), File(folder, pack.voiceDetector.name))
            }
            val settings = SpeechSettings(language.engineLanguage)
            try {
                val first = attempt {
                    readLive(opened.getOrThrow(), settings, blocks) { withContext(Dispatchers.Main) { onPartial(it) } }
                }
                if (first.isFailure) recorder.requestStop()
                capture.join()
                ensureActive()
                reachedTheLimit = kept.sumOf { it.size.toLong() } >= longestMillis * SPEECH_SAMPLE_RATE / 1000L
                speechHeard(kept, first) { attempt { readWhole(opened.getOrThrow(), settings, kept) } }
            } finally {
                opened.getOrNull()?.close()
            }
        }
    }
}

private class SpokenSoFar {
    private val settled = mutableListOf<SpokenWord>()

    private var draft = ""

    fun take(update: SpeechUpdate): String {
        settled += update.settled
        update.draft?.let { draft = it }
        return listOf(settledText(), draft).filter { it.isNotEmpty() }.joinToString(" ")
    }

    fun settledText(): String = spokenText(settled)
}

private suspend fun readLive(
    engine: SpeechEngine,
    settings: SpeechSettings,
    blocks: Channel<FloatArray>,
    onText: suspend (String) -> Unit,
): String {
    val spoken = SpokenSoFar()
    val whole = attempt {
        engine.live(settings).use { live ->
            speechLeadIn().takeIf { it.isNotEmpty() }?.let { val _ = spoken.take(live.push(it)) }
            for (block in blocks) onText(spoken.take(live.push(block)))
            spoken.take(live.finish())
        }
    }
    return whole.getOrElse { failure -> spoken.settledText().ifEmpty { throw failure } }
}

private fun readWhole(engine: SpeechEngine, settings: SpeechSettings, sound: List<FloatArray>): String {
    val spoken = SpokenSoFar()
    return engine.recording(settings).use { recording ->
        sound.forEach { recording.push(it) }
        recording.finish()
        while (true) {
            val _ = spoken.take(recording.next() ?: break)
        }
        spoken.settledText()
    }
}

@Composable
fun rememberSpeechSession(): SpeechSession {
    val context = LocalContext.current.applicationContext
    val scope = rememberCoroutineScope()
    val session = remember(context, scope) { SpeechSession(context, scope) }
    LaunchedEffect(Unit) { SpeechShelf.look(context) }
    DisposableEffect(session) { onDispose { session.cancel() } }
    return session
}

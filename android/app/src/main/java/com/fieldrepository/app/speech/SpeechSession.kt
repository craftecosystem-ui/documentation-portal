package com.fieldrepository.app.speech

import android.content.Context
import android.os.SystemClock
import android.view.HapticFeedbackConstants
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import com.craftecosystem.speech.SpeechEngine
import com.craftecosystem.speech.SpeechSettings
import com.craftecosystem.speech.SpeechUpdate
import com.craftecosystem.speech.SpokenWord
import com.craftecosystem.speech.spokenText
import com.fieldrepository.app.data.attempt
import com.fieldrepository.app.ui.Text
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

private const val LONGEST_DICTATION_MILLIS = 4 * 60 * 1000L

private const val WARNING_SECONDS = 30

private const val BLOCK_SAMPLES = 1_600

private const val PIECE_MILLIS = 2_000L

const val SPEECH_LONGEST_REACHED: String =
    "That was the longest one dictation can be, and it is written down. Tap the microphone to go on."

const val SPEECH_MICROPHONE_HELD: String =
    "A call or another app is using the microphone. What you say now is not recorded."

const val SPEECH_NOTHING_RECORDED: String = "Nothing was recorded. Tap the microphone and speak."

internal fun speechSecondsLeft(samples: Long, longestMillis: Long): Int? {
    val left = (longestMillis * SPEECH_SAMPLE_RATE / 1000L - samples).coerceAtLeast(0L)
    return ((left + SPEECH_SAMPLE_RATE - 1) / SPEECH_SAMPLE_RATE).toInt().takeIf { it <= WARNING_SECONDS }
}

internal fun speechHintSentence(microphoneHeld: Boolean, secondsLeft: Int?): String = when {
    microphoneHeld -> SPEECH_MICROPHONE_HELD
    secondsLeft != null -> speechEndSentence(secondsLeft)
    else -> "Listening — speak now."
}

internal fun speechEndSentence(secondsLeft: Int): String =
    "This dictation ends in $secondsLeft ${if (secondsLeft == 1) "second" else "seconds"}. Then tap the microphone to go on."

data class SpeechUnheard(
    val recording: File?,
    val engineStopped: Boolean,
    val toCheck: String? = null,
    val doubt: SpeechDoubt? = null,
)

@Stable
class SpeechSession internal constructor(
    private val context: Context,
    private val scope: CoroutineScope,
    private val recorder: SpeechSource = SpeechRecorder(),
    private val longestMillis: Long = LONGEST_DICTATION_MILLIS,
    private val onScreen: Boolean = false,
) {
    internal val account = SpeechKept.account(context)

    private var job: Job? = null

    private var tape: SpeechTape? = null

    private var reachedTheLimit = false

    @Volatile private var asked = false

    internal var endedUnasked by mutableIntStateOf(0)
        private set

    internal var handed by mutableIntStateOf(0)
        private set

    internal var shown = 0

    private var handedAt = 0L

    private val fieldIsCurrent: Boolean get() = !onScreen || shown == handed

    var unheard by mutableStateOf<SpeechUnheard?>(null)
        private set

    val microphoneHeld: Boolean get() = recorder.held

    var secondsLeft by mutableStateOf<Int?>(null)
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
        current = this
        asked = false
        val (language, pack) = installed
        val running = account?.let { SpeechKept.begin(context, it, tag) }
        tape = running
        job = scope.launch {
            val spoken = SpokenSoFar()
            val heard = listen(language, pack, running, spoken, onWriting) {
                val piece = if (fieldIsCurrent && SystemClock.elapsedRealtime() - handedAt >= PIECE_MILLIS) spoken.piece() else ""
                if (piece.isNotEmpty()) {
                    onText(piece)
                    handed += 1
                    handedAt = SystemClock.elapsedRealtime()
                }
                onPartial(spoken.rest())
            }
            while (!fieldIsCurrent) delay(50)
            tape = null
            onPartial("")
            val words = (heard as? SpeechHeard.Words)?.let { if (it.doubt == SpeechDoubt.SECOND_READING) it.text else spoken.rest() }.orEmpty()
            if (words.isNotEmpty()) onText(words)
            val recording = if (account == null || running == null) {
                null
            } else if (heard is SpeechHeard.NothingUnderstood || heard is SpeechHeard.Words && heard.doubt != null) {
                SpeechKept.finish(context, account, running)
            } else {
                withContext(NonCancellable) { SpeechKept.discard(account, running) }
                null
            }
            when (heard) {
                is SpeechHeard.Words -> {
                    if (heard.doubt == null) SpeechShelf.answered(tag)
                    onEnd()
                    if (heard.doubt != null) unheard = SpeechUnheard(recording, engineStopped = false, toCheck = heard.text, doubt = heard.doubt)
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

    fun stop() {
        asked = true
        recorder.requestStop()
    }

    fun cancel() {
        val ending = job
        val left = tape
        job = null
        tape = null
        ending?.cancel()
        recorder.close()
        if (current === this) current = null
        if (account != null && left != null) SpeechKept.leave(context, account, left, ending)
    }

    suspend fun keep(sound: FloatArray, engineStopped: Boolean, tag: String? = null) {
        val recording = account?.let { owner ->
            val whole = SpeechKept.begin(context, owner, tag)
            withContext(Dispatchers.IO) { whole.write(sound) }
            SpeechKept.finish(context, owner, whole)
        }
        unheard = SpeechUnheard(recording, engineStopped)
    }

    fun closeUnheard() {
        unheard = null
    }

    fun deleteUnheard(recording: File? = unheard?.recording) {
        if (account != null && recording != null) SpeechKept.delete(context, account, recording)
        unheard = null
    }

    private suspend fun listen(
        language: SpeechLanguage,
        pack: SpeechPack,
        running: SpeechTape?,
        spoken: SpokenSoFar,
        onWriting: () -> Unit,
        onSpoken: () -> Unit,
    ): SpeechHeard = coroutineScope {
        val blocks = Channel<FloatArray>(Channel.UNLIMITED)
        val kept = mutableListOf<FloatArray>()
        var atTheMicrophone: SpeechDoubt? = null
        val capture = launch(Dispatchers.IO) {
            try {
                var samples = 0L
                atTheMicrophone = recorder.read(longestMillis, BLOCK_SAMPLES) { block ->
                    kept += block
                    samples += block.size
                    secondsLeft = speechSecondsLeft(samples, longestMillis)
                    val _ = blocks.trySend(block)
                    running?.write(block)
                }
            } finally {
                secondsLeft = null
                val _ = blocks.close()
                if (isActive) {
                    recorder.close()
                    if (!asked) endedUnasked += 1
                }
            }
            withContext(Dispatchers.Main) { onWriting() }
        }
        hear(context, language, pack, blocks, spoken, onSpoken) { engineStopped ->
            if (engineStopped) recorder.requestStop()
            capture.join()
            reachedTheLimit = kept.sumOf { it.size.toLong() } >= longestMillis * SPEECH_SAMPLE_RATE / 1000L
            SpeechSound(kept, atTheMicrophone)
        }
    }

    internal companion object {
        var current by mutableStateOf<SpeechSession?>(null)
    }
}

private class SpeechSound(val blocks: List<FloatArray>, val doubt: SpeechDoubt? = null)

private suspend fun hear(
    context: Context,
    language: SpeechLanguage,
    pack: SpeechPack,
    blocks: Channel<FloatArray>,
    spoken: SpokenSoFar,
    onSpoken: () -> Unit,
    wholeSound: suspend (engineStopped: Boolean) -> SpeechSound,
): SpeechHeard = withContext(Dispatchers.Default) {
    val opened = attempt {
        val folder = SpeechShelf.store(context).folder(pack)
        SpeechEngine(File(folder, pack.model.name), File(folder, pack.voiceDetector.name))
    }
    val settings = SpeechSettings(language.engineLanguage)
    try {
        val first = reading(spoken) {
            readLive(opened.getOrThrow(), settings.copy(beam = language.liveBeam), blocks, spoken) { withContext(Dispatchers.Main) { onSpoken() } }
        }
        val sound = wholeSound(first.failure != null)
        ensureActive()
        speechHeard(sound.blocks, first, sound.doubt) {
            val again = SpokenSoFar()
            reading(again) { readWhole(opened.getOrThrow(), settings, sound.blocks, again) }
        }
    } finally {
        opened.getOrNull()?.close()
    }
}

internal suspend fun writeDownRecording(
    context: Context,
    tag: String,
    recording: File,
    onPartial: (String) -> Unit,
): SpeechHeard? {
    val (language, pack) = SpeechShelf.installedFor(tag) ?: return null
    val sound = withContext(Dispatchers.IO) {
        speechWaveBlocks(recording.readBytes(), BLOCK_SAMPLES)
    }
    val blocks = Channel<FloatArray>(Channel.UNLIMITED)
    sound.forEach { val _ = blocks.trySend(it) }
    val _ = blocks.close()
    val spoken = SpokenSoFar()
    return hear(context, language, pack, blocks, spoken, { onPartial(spoken.rest()) }) { SpeechSound(sound) }
}

internal class SpokenSoFar {
    private val settled = mutableListOf<SpokenWord>()

    private var draft = ""

    private var handed = 0

    fun take(update: SpeechUpdate) {
        settled += update.settled
        update.draft?.let { draft = it }
    }

    fun forgetDraft() {
        draft = ""
    }

    fun words(): List<SpokenWord> = settled.toList()

    fun whole(): String = oneStop(joined(spokenText(settled), draft))

    fun rest(): String = oneStop(joined(spokenText(settled.drop(handed)), draft))

    fun piece(): String {
        val end = settled.indexOfLast { !it.joinsPrevious }
        if (end <= handed) return ""
        return oneStop(spokenText(settled.subList(handed, end))).also { handed = end }
    }

    private fun joined(vararg parts: String) = parts.filter { it.isNotEmpty() }.joinToString(" ")

    private fun oneStop(text: String) = text.replace(TWO_STOPS, "$1")
}

private val TWO_STOPS = Regex("([।॥])\\s*\\.")

private inline fun reading(spoken: SpokenSoFar, read: () -> Unit): SpeechReading {
    val failure = attempt { read() }.exceptionOrNull()
    if (failure != null) spoken.forgetDraft()
    return SpeechReading(spoken.whole(), failure, spoken.words())
}

private suspend fun readLive(
    engine: SpeechEngine,
    settings: SpeechSettings,
    blocks: Channel<FloatArray>,
    spoken: SpokenSoFar,
    onSpoken: suspend () -> Unit,
) {
    engine.live(settings).use { live ->
        speechLeadIn().takeIf { it.isNotEmpty() }?.let { spoken.take(live.push(it)) }
        for (block in blocks) {
            spoken.take(live.push(block))
            onSpoken()
        }
        spoken.take(live.finish())
    }
}

private fun readWhole(engine: SpeechEngine, settings: SpeechSettings, sound: List<FloatArray>, spoken: SpokenSoFar) {
    engine.recording(settings).use { recording ->
        sound.forEach { recording.push(it) }
        recording.finish()
        while (true) {
            spoken.take(recording.next() ?: break)
        }
        spoken.forgetDraft()
    }
}

@Composable
fun SpeechListeningHint(listening: Boolean) {
    if (!listening) return
    val session = SpeechSession.current
    val sentence = speechHintSentence(session?.microphoneHeld == true, session?.secondsLeft)
    Text(sentence, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
}

@Composable
fun rememberSpeechSession(): SpeechSession {
    val context = LocalContext.current.applicationContext
    val scope = rememberCoroutineScope()
    val session = remember(context, scope) { SpeechSession(context, scope, onScreen = true) }
    val handed = session.handed
    SideEffect { session.shown = handed }
    LaunchedEffect(Unit) { SpeechShelf.look(context) }
    val view = LocalView.current
    val ending = session.secondsLeft != null
    val ended = session.endedUnasked
    LaunchedEffect(ending) { if (ending) { val _ = view.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS) } }
    LaunchedEffect(ended) { if (ended > 0) { val _ = view.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS) } }
    DisposableEffect(session) { onDispose { session.cancel() } }
    return session
}

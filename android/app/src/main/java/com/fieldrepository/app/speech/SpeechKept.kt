package com.fieldrepository.app.speech

import android.content.Context
import android.widget.Toast
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import com.fieldrepository.app.data.AppScope
import com.fieldrepository.app.data.TokenStore
import com.fieldrepository.app.data.attempt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.RandomAccessFile
import java.time.Instant
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

private const val SHORTEST_KEPT_SAMPLES = 2 * SPEECH_SAMPLE_RATE

private const val UNFINISHED = "part"

private const val CUT_OFF = "-cut"

private val KEPT_NAME = Regex("dictation-(?:([a-z]{2,3}-[A-Z]{2})-)?(\\d{13})-.+")

internal data class SpeechKeptFacts(val tag: String?, val spokenAt: Instant, val seconds: Long, val cutOff: Boolean)

internal fun speechKeptFacts(recording: File): SpeechKeptFacts {
    val named = KEPT_NAME.matchEntire(recording.nameWithoutExtension)
    return SpeechKeptFacts(
        tag = named?.groupValues?.get(1)?.ifEmpty { null },
        spokenAt = Instant.ofEpochMilli(named?.groupValues?.get(2)?.toLong() ?: recording.lastModified()),
        seconds = (recording.length() - SPEECH_WAVE_HEADER_BYTES).coerceAtLeast(0L) / (SPEECH_SAMPLE_RATE * 2),
        cutOff = recording.nameWithoutExtension.endsWith(CUT_OFF),
    )
}

internal class SpeechKeptFolder(private val root: File) {
    private fun of(account: String) = File(root, UUID.nameUUIDFromBytes(account.toByteArray()).toString())

    fun begin(account: String, tag: String? = null, at: Instant = Instant.now()): SpeechTape {
        val named = listOfNotNull("dictation", tag, at.toEpochMilli(), UUID.randomUUID()).joinToString("-")
        return SpeechTape(File(of(account), "$named.$UNFINISHED"))
    }

    fun settle(recording: File) {
        val settled = File(recording.parentFile, "${recording.nameWithoutExtension.removeSuffix(CUT_OFF)}.wav")
        if (settled != recording) { val _ = recording.renameTo(settled) }
    }

    fun recordings(account: String): List<File> {
        val folder = of(account)
        root.listFiles().orEmpty().filter { it.isFile && it.extension == "wav" }.forEach { unowned ->
            if (folder.isDirectory || folder.mkdirs()) { val _ = unowned.renameTo(File(folder, unowned.name)) }
        }
        folder.listFiles().orEmpty()
            .filter { it.extension == UNFINISHED && !SpeechTape.isRunning(it) }
            .forEach { val _ = attempt { finishSpeechWave(it, cutOff = true) } }
        return folder.listFiles().orEmpty().filter { it.extension == "wav" }.sortedBy { speechKeptFacts(it).spokenAt }
    }
}

internal class SpeechTape(private val unfinished: File) {
    private var file: RandomAccessFile? = null

    private var failed = false

    @Volatile var samples = 0
        private set

    val worthKeeping: Boolean get() = samples >= SHORTEST_KEPT_SAMPLES

    init {
        running += unfinished.path
    }

    fun write(block: FloatArray) {
        if (failed) return
        failed = attempt {
            val open = file ?: open()
            open.write(speechWaveSamples(block))
            samples += block.size
        }.isFailure
    }

    private fun open(): RandomAccessFile {
        val folder = checkNotNull(unfinished.parentFile)
        check(folder.isDirectory || folder.mkdirs())
        return RandomAccessFile(unfinished, "rw").also {
            file = it
            it.write(speechWaveHeader(0))
        }
    }

    fun finish(): File? {
        close()
        val finished = if (failed || samples == 0) null else attempt { finishSpeechWave(unfinished) }.getOrNull()
        if (finished == null) discard()
        return finished
    }

    fun discard() {
        close()
        val _ = attempt { unfinished.delete() }
    }

    private fun close() {
        val _ = attempt { file?.close() }
        file = null
        running -= unfinished.path
    }

    companion object {
        private val running: MutableSet<String> = ConcurrentHashMap.newKeySet()

        fun isRunning(file: File) = file.path in running
    }
}

private fun finishSpeechWave(unfinished: File, cutOff: Boolean = false): File {
    val spoken = unfinished.lastModified()
    val bytes = (unfinished.length() - SPEECH_WAVE_HEADER_BYTES).toInt() / 2 * 2
    if (bytes <= 0) {
        check(unfinished.delete())
        error("The recording is empty.")
    }
    RandomAccessFile(unfinished, "rw").use { it.write(speechWaveHeader(bytes)) }
    val mark = if (cutOff && bytes / 2 >= SHORTEST_KEPT_SAMPLES) CUT_OFF else ""
    val finished = File(unfinished.parentFile, "${unfinished.nameWithoutExtension}$mark.wav")
    check(unfinished.renameTo(finished))
    val _ = finished.setLastModified(spoken)
    return finished
}

internal fun speechKeptAtSignOut(count: Int): String =
    if (count == 1) {
        "1 recorded dictation stays on this phone. Sign in to this account again to hear it."
    } else {
        "$count recorded dictations stay on this phone. Sign in to this account again to hear them."
    }

object SpeechKept {
    private val listed = mutableStateMapOf<String, List<File>>()

    private val answered = mutableStateMapOf<String, Boolean>()

    private val underWay: MutableSet<Pair<String, SpeechTape>> = ConcurrentHashMap.newKeySet()

    private fun folder(context: Context) =
        SpeechKeptFolder(File(context.applicationContext.noBackupFilesDir, "speech-kept"))

    internal fun account(context: Context): String? = TokenStore(context.applicationContext).getUser()?.id

    internal fun recordings(account: String?): List<File> = listed[account].orEmpty()

    internal fun cutOff(account: String?): List<File> =
        recordings(account).filter { speechKeptFacts(it).cutOff && answered[it.path] != true }

    internal suspend fun look(context: Context, account: String) {
        val found = withContext(Dispatchers.IO) { folder(context).recordings(account) }
        withContext(Dispatchers.Main) { listed[account] = found }
    }

    internal fun begin(context: Context, account: String, tag: String?): SpeechTape =
        folder(context).begin(account, tag).also { underWay += account to it }

    internal suspend fun finish(context: Context, account: String, tape: SpeechTape): File? {
        val recording = withContext(Dispatchers.IO) { tape.finish() }
        underWay -= account to tape
        look(context, account)
        return recording
    }

    internal suspend fun discard(account: String, tape: SpeechTape) {
        underWay -= account to tape
        withContext(Dispatchers.IO) { tape.discard() }
    }

    internal fun leave(context: Context, account: String, tape: SpeechTape, ending: Job?) {
        AppScope.io.launch {
            ending?.join()
            if (tape.worthKeeping) { val _ = finish(context, account, tape) } else discard(account, tape)
        }
    }

    internal fun settle(context: Context, account: String, recording: File) {
        answered[recording.path] = true
        AppScope.io.launch {
            folder(context).settle(recording)
            look(context, account)
        }
    }

    internal fun delete(context: Context, account: String, recording: File) {
        AppScope.io.launch {
            val _ = attempt { recording.delete() }
            look(context, account)
        }
    }

    fun signingOut(context: Context, account: String?) {
        if (account == null) return
        val app = context.applicationContext
        val speaking = underWay.count { (owner, tape) -> owner == account && tape.worthKeeping }
        AppScope.io.launch {
            val kept = attempt { folder(app).recordings(account).size }.getOrDefault(0) + speaking
            if (kept == 0) return@launch
            withContext(Dispatchers.Main) { Toast.makeText(app, speechKeptAtSignOut(kept), Toast.LENGTH_LONG).show() }
        }
    }
}

@Composable
fun rememberKeptRecordings(): List<File> {
    val context = LocalContext.current.applicationContext
    val account = remember { SpeechKept.account(context) } ?: return emptyList()
    LaunchedEffect(account) { SpeechKept.look(context, account) }
    return SpeechKept.recordings(account)
}

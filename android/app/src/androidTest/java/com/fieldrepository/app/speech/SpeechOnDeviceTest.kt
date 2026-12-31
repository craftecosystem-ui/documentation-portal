package com.fieldrepository.app.speech

import android.app.Activity
import android.app.ActivityManager
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Debug
import android.os.Handler
import android.os.Looper
import android.os.Process
import android.os.SystemClock
import android.util.Log
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.runner.lifecycle.ActivityLifecycleMonitorRegistry
import androidx.test.runner.lifecycle.Stage
import com.craftecosystem.speech.SpeechEngine
import com.craftecosystem.speech.SpeechSettings
import com.fieldrepository.app.BuildConfig
import com.fieldrepository.app.MainActivity
import com.fieldrepository.app.data.TokenStore
import com.fieldrepository.app.data.UserDto
import com.fieldrepository.app.data.openAppIntent
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import okhttp3.OkHttpClient
import okhttp3.Request
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.Random
import java.util.UUID
import kotlin.math.PI
import kotlin.math.sin

private class SoundFromFile(
    private val samples: FloatArray,
    private val paced: Boolean,
    private val doubt: SpeechDoubt? = null,
) : SpeechSource {
    @Volatile private var stopped = false

    override fun start(): String? {
        stopped = false
        return null
    }

    override fun read(limitMillis: Long, blockSamples: Int, onBlock: (FloatArray) -> Unit): SpeechDoubt? {
        val started = SystemClock.elapsedRealtime()
        var at = 0
        val until = minOf(samples.size.toLong(), limitMillis * SPEECH_SAMPLE_RATE / 1000L).toInt()
        while (at < until && !stopped) {
            val end = minOf(at + blockSamples, until)
            if (paced) SystemClock.sleep((started + end * 1000L / SPEECH_SAMPLE_RATE - SystemClock.elapsedRealtime()).coerceAtLeast(0L))
            onBlock(samples.copyOfRange(at, end))
            at = end
        }
        return doubt
    }

    override fun requestStop() {
        stopped = true
    }

    override fun close() = requestStop()
}

class SpeechOnDeviceTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext.applicationContext
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private val afterThis = Handler(Looper.getMainLooper())
    private val server = BuildConfig.DEFAULT_API_BASE_URL.removeSuffix("api/")

    private var latestPieces = 0

    private fun say(line: String) {
        val _ = Log.i("SPEECHAPP", line)
    }

    private fun clip(name: String): FloatArray {
        val request = Request.Builder().url("${server}clips/$name.wav").build()
        val wave = OkHttpClient().newCall(request).execute().use { it.body.bytes() }
        val sound = ByteBuffer.wrap(wave, 44, wave.size - 44).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer()
        return FloatArray(sound.remaining()) { sound.get(it) / 32_768f }
    }

    private suspend fun install(tag: String) {
        val pack = SpeechShelf.packs.first { it.id == SPEECH_LANGUAGES.first { row -> row.tag == tag }.packId }
        val started = SystemClock.elapsedRealtime()
        withContext(Dispatchers.Main) { SpeechShelf.install(context, pack) }
        withTimeout(180_000) {
            while (SpeechShelf.status(pack).stage != SpeechPackStage.READY) {
                assertEquals(null, SpeechShelf.status(pack).problem)
                delay(100)
            }
        }
        assertEquals("The packed files were left behind.", 0L, SpeechShelf.store(context).keptBytes(pack))
        say("$tag installed in ${SystemClock.elapsedRealtime() - started} ms")
    }

    private suspend fun dictate(tag: String, samples: FloatArray, paced: Boolean, doubt: SpeechDoubt? = null): Pair<SpeechSession, String> {
        val ended = CompletableDeferred<String>()
        var words = ""
        var pieces = 0
        var partials = 0
        val started = SystemClock.elapsedRealtime()
        val processor = Process.getElapsedCpuTime()
        val session = SpeechSession(context, scope, SoundFromFile(samples, paced, doubt))
        withContext(Dispatchers.Main) {
            session.start(
                tag = tag,
                onPartial = { if (it.isNotEmpty()) partials += 1 },
                onWriting = {},
                onEnd = { val _ = afterThis.post { val _ = ended.complete(words) } },
                onText = {
                    words = "$words $it".trim()
                    pieces += 1
                },
                onProblem = { val _ = ended.completeExceptionally(AssertionError(it)) },
            )
        }
        val text = withTimeout(240_000) { ended.await() }
        val seconds = samples.size / SPEECH_SAMPLE_RATE.toDouble()
        say(
            "$tag paced=$paced audio=%.2fs wall=%.2fs processorPerAudio=%.3f partials=%d pieces=%d memory=%dMB | %s".format(
                seconds,
                (SystemClock.elapsedRealtime() - started) / 1000.0,
                (Process.getElapsedCpuTime() - processor) / 1000.0 / seconds,
                partials,
                pieces,
                memory(),
                text,
            ),
        )
        latestPieces = pieces
        return session to text
    }

    private fun roomSound(level: Double): FloatArray {
        val random = Random(7)
        var low = 0.0
        return FloatArray(8 * SPEECH_SAMPLE_RATE) {
            low = 0.98 * low + level * random.nextGaussian()
            (low + 2 * level * sin(2 * PI * 50 * it / SPEECH_SAMPLE_RATE)).toFloat()
        }
    }

    private fun memory(): Long = Debug.getPss() / 1024L

    @Test
    fun packsAreFetchedAndWriteWhatIsSpoken() = runBlocking {
        assumeTrue(BuildConfig.SPEECH_TRY_OUT)
        val memory = ActivityManager.MemoryInfo().also {
            context.getSystemService(ActivityManager::class.java).getMemoryInfo(it)
        }
        say("phone memory ${memory.totalMem / 1_000_000} MB, app ${memory()} MB before any pack")
        listOf(
            Triple("hi-IN", "hi_in-1", 0x0900..0x097F),
            Triple("bn-IN", "bn_in-1", 0x0980..0x09FF),
            Triple("or-IN", "or_in-1", 0x0B00..0x0B7F),
        ).forEach { (tag, name, script) ->
            install(tag)
            val (_, text) = dictate(tag, clip(name), paced = true)
            val letters = text.filter { it.isLetter() }
            assertTrue("$tag wrote nothing.", letters.isNotEmpty())
            assertTrue("$tag wrote in another script: $text", letters.count { it.code in script } > letters.length * 0.7)
        }

        fun signIn(account: String?) =
            TokenStore(context).setUser(account?.let { UserDto(id = it, email = "$it@example.org", name = it, role = "DESIGNER") })
        val invented = mutableListOf<String>()
        val unspoken = mapOf(
            "silence" to FloatArray(4 * SPEECH_SAMPLE_RATE),
            "a quiet room" to roomSound(level = 0.0005),
            "a loud room" to roomSound(level = 0.005),
        )
        SPEECH_LANGUAGES.filter { it.switchedOn }.forEach { language ->
            if (SpeechShelf.installedFor(language.tag) == null) install(language.tag)
            unspoken.forEach { (sound, samples) ->
                val (session, words) = dictate(language.tag, samples, paced = false)
                if (words.isNotEmpty()) invented += "${language.name}, $sound: $words"
                withContext(Dispatchers.Main) { session.deleteUnheard() }
            }
        }
        assertEquals("Words were written though nobody spoke.", emptyList<String>(), invented)
        signIn("asha")
        val (quiet, silence) = dictate("hi-IN", FloatArray(4 * SPEECH_SAMPLE_RATE), paced = false)
        assertEquals("", silence)
        val recording = quiet.unheard?.recording
        assertNotNull("Nothing was understood and the recording was not kept.", recording)
        assertEquals(44L + 2L * 4L * SPEECH_SAMPLE_RATE, recording!!.length())
        withContext(Dispatchers.Main) { SpeechKept.signingOut(context, "asha") }
        signIn("ravi")
        SpeechKept.look(context, "ravi")
        assertTrue("Another account was shown the recording.", SpeechKept.recordings(SpeechKept.account(context)).isEmpty())
        signIn("asha")
        SpeechKept.look(context, "asha")
        assertTrue("The recording was lost at signing out.", recording in SpeechKept.recordings(SpeechKept.account(context)))

        val interrupted = SpeechSession(context, scope, SoundFromFile(clip("hi_in-1"), paced = true))
        withContext(Dispatchers.Main) {
            interrupted.start("hi-IN", {}, {}, {}, {}, { throw AssertionError(it) })
            delay(4_000)
            interrupted.cancel()
        }
        withTimeout(20_000) { while (SpeechKept.recordings("asha").size < 2) delay(100) }
        withContext(Dispatchers.Main) {
            quiet.deleteUnheard()
            SpeechKept.recordings("asha").filter { it != recording }.forEach { SpeechKept.delete(context, "asha", it) }
        }
        withTimeout(10_000) { while (SpeechKept.recordings("asha").isNotEmpty()) delay(100) }

        val minute = listOf("hi_in-1", "hi_in-2", "hi_in-3").map { clip(it) }.reduce(FloatArray::plus)
        val (whole, _) = dictate("hi-IN", minute, paced = true)
        assertTrue("No words were written before the end of a long dictation.", latestPieces > 1)
        assertEquals("A dictation written to its end was put in doubt.", null, whole.unheard)
        assertTrue("A dictation written to its end was kept.", SpeechKept.recordings("asha").isEmpty())

        val (lost, first) = dictate("hi-IN", clip("hi_in-1"), paced = false, doubt = SpeechDoubt.SOUND_LOST)
        val doubted = checkNotNull(lost.unheard)
        assertEquals(SpeechDoubt.SOUND_LOST, doubted.doubt)
        assertTrue("The words before the loss were not written.", first.isNotEmpty())
        assertTrue("The recording with a loss was not kept.", doubted.recording in SpeechKept.recordings("asha"))
        withContext(Dispatchers.Main) { lost.deleteUnheard() }
        withTimeout(10_000) { while (SpeechKept.recordings("asha").isNotEmpty()) delay(100) }

        val broken = FloatArray(SPEECH_SAMPLE_RATE) { Float.NaN }
        val (failed, nothing) = dictate("hi-IN", broken, paced = false)
        assertEquals("", nothing)
        assertTrue("The engine did not stop.", checkNotNull(failed.unheard).engineStopped)
        withContext(Dispatchers.Main) { failed.deleteUnheard() }
        withTimeout(10_000) { while (SpeechKept.recordings("asha").isNotEmpty()) delay(100) }
        assertEquals("A pack that stopped once is no longer offered.", SpeechPackPlace.LAST, SpeechShelf.place(context, "hi-IN", online = false))
        val (_, afterwards) = dictate("hi-IN", clip("hi_in-1"), paced = false)
        assertTrue("Nothing was written after the engine had stopped once.", afterwards.isNotEmpty())
        assertEquals("A pack that writes again stays behind.", SpeechPackPlace.FIRST, SpeechShelf.place(context, "hi-IN", online = false))

        val twenty = 20 * SPEECH_SAMPLE_RATE
        val (halfway, begun) = dictate("hi-IN", minute.copyOf().also { it[twenty] = Float.NaN }, paced = true)
        val stopped = checkNotNull(halfway.unheard)
        assertEquals(SpeechDoubt.ENGINE_STOPPED, stopped.doubt)
        val keptWhole = checkNotNull(stopped.recording)
        assertTrue("The recording ends before the stop.", keptWhole.length() >= 44L + 2L * twenty)
        val fromTheFile = writeDownRecording(context, "hi-IN", keptWhole) {}
        assertTrue("The kept recording was not written down: $fromTheFile", fromTheFile is SpeechHeard.Words)
        val wholeText = (fromTheFile as SpeechHeard.Words).text
        say("stopped at 20 s | $begun | from the file | $wholeText")
        assertTrue("The file gave fewer words than the dictation that stopped.", wholeText.split(" ").size >= begun.split(" ").size)
        withContext(Dispatchers.Main) { halfway.deleteUnheard() }
        withTimeout(10_000) { while (SpeechKept.recordings("asha").isNotEmpty()) delay(100) }

        val (language, pack) = checkNotNull(SpeechShelf.installedFor("hi-IN"))
        val files = SpeechShelf.store(context).folder(pack)
        val empty = SpeechEngine(File(files, pack.model.name), File(files, pack.voiceDetector.name)).use { engine ->
            val settings = SpeechSettings(language.engineLanguage)
            (0..4).filter { start ->
                val part = FloatArray(twenty) { minute[(it + start * 2 * SPEECH_SAMPLE_RATE) % minute.size] }
                val failure = runCatching {
                    engine.live(settings.copy(beam = language.liveBeam)).use { live ->
                        val _ = live.push(part)
                        live.push(floatArrayOf(Float.NaN))
                    }
                }.exceptionOrNull()
                assertNotNull("The engine did not stop.", failure)
                val again = engine.recording(settings).use { recording ->
                    recording.push(part)
                    recording.finish()
                    generateSequence { recording.next() }.flatMap { it.settled }.toList()
                }
                say("read again after a stop, from ${start * 2} s: ${again.size} words")
                again.isEmpty()
            }
        }
        assertEquals("The second reading after a stop was empty.", emptyList<Int>(), empty)

        val folder = File(context.noBackupFilesDir, "speech-kept/${UUID.nameUUIDFromBytes("asha".toByteArray())}")
        File(folder, "dictation-hi-IN-1767139200000-killed.part").writeBytes(speechWaveHeader(0) + speechWaveSamples(minute))
        SpeechKept.look(context, "ravi")
        assertTrue("Another account was told of it.", SpeechKept.recordings("ravi").isEmpty())
        SpeechKept.look(context, "asha")
        val killed = SpeechKept.recordings("asha").single { speechKeptFacts(it).cutOff }
        val written = writeDownRecording(context, checkNotNull(speechKeptFacts(killed).tag), killed) {}
        assertTrue("The killed dictation was not written down: $written", written is SpeechHeard.Words)
        say("killed dictation written down | ${(written as SpeechHeard.Words).text}")
        withContext(Dispatchers.Main) {
            assertEquals(listOf(killed), SpeechKept.cutOff("asha"))
            SpeechKept.settle(context, "asha", killed)
            assertTrue("An answered offer still stood.", SpeechKept.cutOff("asha").isEmpty())
        }
        withTimeout(10_000) { while (killed in SpeechKept.recordings("asha")) delay(100) }
        val later = SpeechKept.recordings("asha").single()
        withContext(Dispatchers.Main) { SpeechKept.delete(context, "asha", later) }
        withTimeout(10_000) { while (SpeechKept.recordings("asha").isNotEmpty()) delay(100) }

        val longest = CompletableDeferred<String>()
        var beforeTheLimit = ""
        val limited = SpeechSession(context, scope, SoundFromFile(clip("hi_in-1"), paced = false), longestMillis = 3_000)
        withContext(Dispatchers.Main) {
            limited.start("hi-IN", {}, {}, {}, { beforeTheLimit += it }, { val _ = longest.complete(it) })
        }
        assertEquals(SPEECH_LONGEST_REACHED, withTimeout(60_000) { longest.await() })
        assertEquals("An ending nobody asked for is felt once.", 1, limited.endedUnasked)
        assertTrue("The words before the limit were not written.", beforeTheLimit.isNotEmpty())

        val sentences = listOf("hi_in-1", "hi_in-2", "hi_in-3").map { clip(it) }
        val before = memory()
        repeat(20) { round ->
            val _ = dictate("hi-IN", sentences[round % sentences.size], paced = false)
        }
        signIn(null)
        say("memory before twenty dictations $before MB, after ${memory()} MB")
    }

    private fun openCopies(): List<Int> =
        context.getSystemService(ActivityManager::class.java).appTasks.mapNotNull { it.taskInfo }
            .filter { it.baseActivity?.className == MainActivity::class.java.name }
            .map { it.numActivities }

    @Test
    fun openingTheAppAgainFindsTheSameScreenAndLanguage() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        fun resumed(): Activity? {
            var top: Activity? = null
            instrumentation.runOnMainSync {
                top = ActivityLifecycleMonitorRegistry.getInstance().getActivitiesInStage(Stage.RESUMED).firstOrNull()
            }
            return top
        }
        val first = instrumentation.startActivitySync(
            Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
        )
        val chooser = Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*")
        val link = Intent(Intent.ACTION_VIEW, Uri.parse("https://example.org/data"))
            .setClass(context, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        val file = Uri.parse("content://${context.packageName}.fileprovider/none/form.dpwq")
        val launcher = checkNotNull(context.packageManager.getLaunchIntentForPackage(context.packageName))
        listOf(
            "a link" to link,
            "a link in a window of its own" to Intent(link).addFlags(Intent.FLAG_ACTIVITY_MULTIPLE_TASK),
            "a link opened as a document" to Intent(link).addFlags(Intent.FLAG_ACTIVITY_NEW_DOCUMENT),
            "a questionnaire file" to Intent(link).setData(file),
            "a shared questionnaire file" to Intent(link).setAction(Intent.ACTION_SEND).putExtra(Intent.EXTRA_STREAM, file),
            "the recorder's notification" to context.openAppIntent(),
            "a notice" to launcher.addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP),
        ).forEach { (way, intent) ->
            instrumentation.runOnMainSync { first.startActivityForResult(chooser, 1) }
            val leaving = SystemClock.elapsedRealtime() + 15_000
            while (resumed() != null && SystemClock.elapsedRealtime() < leaving) SystemClock.sleep(100)
            assertEquals("The file chooser did not come to the front.", null, resumed())
            context.startActivity(intent)
            val until = SystemClock.elapsedRealtime() + 15_000
            while (resumed() !== first && SystemClock.elapsedRealtime() < until) SystemClock.sleep(100)
            assertTrue("A second copy of the app lies over the first after $way.", resumed() === first)
            while (openCopies() != listOf(1) && SystemClock.elapsedRealtime() < until) SystemClock.sleep(100)
            assertEquals("One task with one activity after $way.", listOf(1), openCopies())
        }
        instrumentation.runOnMainSync { first.finish() }

        SpeechChoice.choose(context, "or-IN")
        assertEquals("or-IN", SpeechChoice.last(context, listOf("hi-IN", "or-IN")))
        assertEquals("hi-IN", SpeechChoice.last(context, listOf("hi-IN", "bn-IN")))
    }

    @Test
    fun noLibraryCarriesAReporterOfItsOwn() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val held = context.packageManager.getPackageInfo(
            context.packageName, PackageManager.GET_PROVIDERS or PackageManager.GET_SERVICES,
        )
        val names = held.providers.orEmpty().map { it.name } + held.services.orEmpty().map { it.name }
        assertEquals(emptyList<String>(), names.filter { "Telemetry" in it || "TransportBackendDiscovery" in it })
    }
}

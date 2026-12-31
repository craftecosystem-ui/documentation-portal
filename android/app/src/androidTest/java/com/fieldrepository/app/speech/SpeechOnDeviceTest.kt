package com.fieldrepository.app.speech

import android.app.Activity
import android.app.ActivityManager
import android.content.Intent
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
import com.fieldrepository.app.BuildConfig
import com.fieldrepository.app.MainActivity
import com.fieldrepository.app.data.TokenStore
import com.fieldrepository.app.data.UserDto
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
import java.nio.ByteBuffer
import java.nio.ByteOrder

private class SoundFromFile(private val samples: FloatArray, private val paced: Boolean) : SpeechSource {
    @Volatile private var stopped = false

    override fun start(): String? {
        stopped = false
        return null
    }

    override fun read(limitMillis: Long, blockSamples: Int, onBlock: (FloatArray) -> Unit) {
        val started = SystemClock.elapsedRealtime()
        var at = 0
        val until = minOf(samples.size.toLong(), limitMillis * SPEECH_SAMPLE_RATE / 1000L).toInt()
        while (at < until && !stopped) {
            val end = minOf(at + blockSamples, until)
            if (paced) SystemClock.sleep((started + end * 1000L / SPEECH_SAMPLE_RATE - SystemClock.elapsedRealtime()).coerceAtLeast(0L))
            onBlock(samples.copyOfRange(at, end))
            at = end
        }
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

    private suspend fun dictate(tag: String, samples: FloatArray, paced: Boolean): Pair<SpeechSession, String> {
        val ended = CompletableDeferred<String>()
        var words = ""
        var partials = 0
        val started = SystemClock.elapsedRealtime()
        val processor = Process.getElapsedCpuTime()
        val session = SpeechSession(context, scope, SoundFromFile(samples, paced))
        withContext(Dispatchers.Main) {
            session.start(
                tag = tag,
                onPartial = { if (it.isNotEmpty()) partials += 1 },
                onWriting = {},
                onEnd = { val _ = afterThis.post { val _ = ended.complete(words) } },
                onText = { words = it },
                onProblem = { val _ = ended.completeExceptionally(AssertionError(it)) },
            )
        }
        val text = withTimeout(240_000) { ended.await() }
        val seconds = samples.size / SPEECH_SAMPLE_RATE.toDouble()
        say(
            "$tag paced=$paced audio=%.2fs wall=%.2fs processorPerAudio=%.3f partials=%d memory=%dMB | %s".format(
                seconds,
                (SystemClock.elapsedRealtime() - started) / 1000.0,
                (Process.getElapsedCpuTime() - processor) / 1000.0 / seconds,
                partials,
                memory(),
                text,
            ),
        )
        return session to text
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

        val longest = CompletableDeferred<String>()
        var written = ""
        val limited = SpeechSession(context, scope, SoundFromFile(clip("hi_in-1"), paced = false), longestMillis = 3_000)
        withContext(Dispatchers.Main) {
            limited.start("hi-IN", {}, {}, {}, { written = it }, { val _ = longest.complete(it) })
        }
        assertEquals(SPEECH_LONGEST_REACHED, withTimeout(60_000) { longest.await() })
        assertTrue("The words before the limit were not written.", written.isNotEmpty())

        val sentences = listOf("hi_in-1", "hi_in-2", "hi_in-3").map { clip(it) }
        val before = memory()
        repeat(20) { round ->
            val _ = dictate("hi-IN", sentences[round % sentences.size], paced = false)
        }
        signIn(null)
        say("memory before twenty dictations $before MB, after ${memory()} MB")
    }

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
        instrumentation.runOnMainSync { first.startActivityForResult(chooser, 1) }
        val leaving = SystemClock.elapsedRealtime() + 15_000
        while (resumed() != null && SystemClock.elapsedRealtime() < leaving) SystemClock.sleep(100)
        assertEquals("The file chooser did not come to the front.", null, resumed())
        context.startActivity(
            Intent(Intent.ACTION_VIEW, Uri.parse("https://example.org/opened-by-a-link"))
                .setClass(context, MainActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
        )
        val until = SystemClock.elapsedRealtime() + 15_000
        while (resumed() !== first && SystemClock.elapsedRealtime() < until) SystemClock.sleep(100)
        assertTrue("A second copy of the app lies over the first.", resumed() === first)
        instrumentation.runOnMainSync { first.finish() }

        SpeechChoice.choose(context, "or-IN")
        assertEquals("or-IN", SpeechChoice.last(context, listOf("hi-IN", "or-IN")))
        assertEquals("hi-IN", SpeechChoice.last(context, listOf("hi-IN", "bn-IN")))
    }
}

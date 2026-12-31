package com.fieldrepository.app.speech

import com.craftecosystem.speech.SpeechUpdate
import com.craftecosystem.speech.SpokenWord
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.file.Files
import java.time.Instant
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SpeechHeardTest {
    private val sound = listOf(floatArrayOf(0f, 0.5f), floatArrayOf(-0.5f, -1f))

    @Test
    fun anEmptyResultIsReadOnceMoreAndThenSaidPlainlyWithTheRecordingKept() {
        var readings = 0
        fun hear(
            first: SpeechReading,
            second: SpeechReading,
            heard: List<FloatArray> = sound,
            atTheMicrophone: SpeechDoubt? = null,
        ): SpeechHeard {
            readings = 0
            return speechHeard(heard, first, atTheMicrophone) {
                readings += 1
                second
            }
        }

        assertEquals(SpeechHeard.Words("नमस्ते"), hear(SpeechReading(" नमस्ते "), SpeechReading("")))
        assertEquals("Words at the first reading need no second.", 0, readings)

        assertEquals(SpeechHeard.Words("नमस्ते", SpeechDoubt.SECOND_READING), hear(SpeechReading(" "), SpeechReading("नमस्ते")))
        assertEquals(1, readings)

        assertEquals(SpeechHeard.NothingUnderstood(sound, null), hear(SpeechReading(""), SpeechReading("")))
        assertEquals("The recording was read more than once more.", 1, readings)

        val stopped = SpeechReading("", IllegalStateException("stopped"))
        assertEquals(SpeechHeard.NothingUnderstood(sound, stopped.failure), hear(stopped, stopped))
        assertEquals(SpeechHeard.Words("नमस्ते", SpeechDoubt.SECOND_READING), hear(stopped, SpeechReading("नमस्ते")))
        assertEquals(
            "An engine that stopped halfway passed for one that finished.",
            SpeechHeard.Words("नमस्ते", SpeechDoubt.ENGINE_STOPPED),
            hear(stopped.copy(text = "नमस्ते"), SpeechReading("")),
        )
        assertEquals(
            SpeechHeard.Words("नमस्ते", SpeechDoubt.SOUND_LOST),
            hear(SpeechReading("नमस्ते"), SpeechReading(""), atTheMicrophone = SpeechDoubt.SOUND_LOST),
        )

        assertEquals(SpeechHeard.NothingRecorded, hear(SpeechReading(""), SpeechReading(""), emptyList()))
        assertEquals(0, readings)
    }

    @Test
    fun lostSoundAndSpeechWithoutWordsAreNoticed() {
        assertFalse("A steady microphone passed for one that lost sound.", speechSoundLost(240_300, 240L * SPEECH_SAMPLE_RATE))
        assertTrue(speechSoundLost(240_000, 239L * SPEECH_SAMPLE_RATE))
        assertTrue(speechSoundLost(5_000, 4L * SPEECH_SAMPLE_RATE))

        fun seconds(count: Int, level: Float) = List(count * 10) { FloatArray(SPEECH_SAMPLE_RATE / 10) { level } }
        fun words(from: Int, until: Int) =
            (from * 2 until until * 2).map { SpokenWord("शब्द", it / 2.0, it / 2.0 + 0.4, false) }
        val talk = seconds(60, 0.1f)
        assertFalse(littleWritten(talk, words(0, 60)))
        assertTrue("A minute was spoken and only its first half written.", littleWritten(talk, words(0, 30)))
        assertTrue("Two invented words hid the gap.", littleWritten(talk, words(0, 30) + words(40, 41)))
        assertFalse("A long pause is no gap.", littleWritten(seconds(30, 0.1f) + seconds(30, 0.01f), words(0, 30)))
        assertFalse("A quiet room is not a dead microphone.", microphoneWasSilent(seconds(30, 0.0001f)))
        assertFalse(microphoneWasSilent(seconds(9, 0f) + seconds(1, 0.1f) + seconds(9, 0f)))
        assertTrue(microphoneWasSilent(talk + seconds(11, 0f)))
        val torn = List(4) { seconds(2, 0.1f) + FloatArray(SPEECH_SAMPLE_RATE / 5) }.flatMap { it }
        assertTrue("Sound torn off in the middle of speech was not noticed.", microphoneWasSilent(torn))
        assertFalse("One short gap is no doubt.", microphoneWasSilent(seconds(2, 0.1f) + FloatArray(SPEECH_SAMPLE_RATE / 5) + seconds(2, 0.1f)))
        val gated = List(4) { seconds(2, 0.1f) + seconds(1, 0.005f) + FloatArray(SPEECH_SAMPLE_RATE / 5) }.flatMap { it }
        assertFalse("A phone that writes a quiet room as zeros was put in doubt.", microphoneWasSilent(gated + seconds(11, 0f)))
        assertFalse("A slow speaker is no gap.", littleWritten(talk, words(0, 60).filterIndexed { at, _ -> at % 4 == 0 }))
    }

    @Test
    fun speechAfterTheLastWrittenWordIsSaidAndTheTextStays() {
        val leadIn = speechLeadIn().size / SPEECH_SAMPLE_RATE.toDouble()
        fun seconds(count: Double, level: Float) = List((count * 10).toInt()) { FloatArray(SPEECH_SAMPLE_RATE / 10) { level } }
        val words = (0 until 10).map { SpokenWord("शब्द", it / 2.0 + leadIn, it / 2.0 + 0.5 + leadIn, false) }
        val text = "शब्द शब्द"
        fun hear(vararg after: List<FloatArray>) =
            speechHeard(seconds(5.0, 0.1f) + after.toList().flatten(), SpeechReading(text, words = words)) { error("The text was read again.") }

        val missing = SpeechHeard.Words(text, SpeechDoubt.LITTLE_WRITTEN)
        assertEquals("The words end at 5 seconds and the speech at 12.", missing, hear(seconds(7.0, 0.1f)))
        assertEquals("After a pause.", missing, hear(seconds(3.0, 0.001f), seconds(4.0, 0.08f)))
        assertEquals("A pause in the lost part hid it.", missing, hear(seconds(1.2, 0.1f), seconds(2.0, 0.001f), seconds(1.2, 0.1f)))

        val whole = SpeechHeard.Words(text)
        assertEquals(whole, hear())
        assertEquals("A breath or a knock at the end is no speech.", whole, hear(seconds(1.5, 0.1f)))
        assertEquals("A quiet room is no speech.", whole, hear(seconds(30.0, 0.04f)))
    }

    @Test
    fun aSavedDictationIsNamedAsEveryOtherFile() {
        val name = speechRecordingName(Instant.parse("2026-12-30T22:42:00Z"))
        assertTrue(name, name.endsWith("_2026-12-31_0412_Dictation_Recording.wav"))
    }

    @Test
    fun aKeptRecordingBelongsToOneAccountAndOutlivesTheApp() {
        val root = Files.createTempDirectory("speech-kept").toFile()
        val folder = SpeechKeptFolder(root)
        val before = File(root, "dictation-before.wav").apply { writeBytes(speechWaveHeader(0)) }

        val tape = folder.begin("asha")
        sound.forEach { tape.write(it) }
        assertEquals("A dictation under way is not a kept recording.", listOf(before.name), folder.recordings("asha").map { it.name })
        val recording = checkNotNull(tape.finish())
        assertEquals(setOf(before.name, recording.name), folder.recordings("asha").map { it.name }.toSet())
        assertTrue("Another account was shown the recording.", folder.recordings("ravi").isEmpty())

        val wave = ByteBuffer.wrap(recording.readBytes()).order(ByteOrder.LITTLE_ENDIAN)
        assertEquals("RIFF", String(wave.array(), 0, 4))
        assertEquals("WAVE", String(wave.array(), 8, 4))
        assertEquals(wave.limit() - 8, wave.getInt(4))
        assertEquals(16_000, wave.getInt(24))
        assertEquals(8, wave.getInt(40))
        assertArrayEquals(
            shortArrayOf(0, 16_384, -16_384, -32_768),
            ShortArray(4) { wave.getShort(44 + it * 2) },
        )

        val cutOff = File(recording.parentFile, "dictation-cut-off.part")
        cutOff.writeBytes(speechWaveHeader(0) + speechWaveSamples(sound.first()))
        val found = folder.recordings("asha").first { it.name == "dictation-cut-off.wav" }
        assertEquals(4, ByteBuffer.wrap(found.readBytes()).order(ByteOrder.LITTLE_ENDIAN).getInt(40))

        folder.begin("ravi").apply { write(sound.first()) }.discard()
        assertTrue(folder.recordings("ravi").isEmpty())
        assertTrue("Three files were expected.", folder.recordings("asha").size == 3)
        assertTrue(root.deleteRecursively())

        fun left(count: Int) = LeftOnThisPhone(count, "recorded dictation", "recorded dictations")
        val entries = LeftOnThisPhone(2, "entry", "entries")
        assertEquals(null, leftAtSignOut(listOf(left(0))))
        assertEquals(
            "1 recorded dictation stays on this phone. Sign in to this account again to go on with it.",
            leftAtSignOut(listOf(left(1), entries.copy(count = 0))),
        )
        assertEquals(
            "2 entries, 1 unfinished form and 3 recorded dictations stay on this phone. Sign in to this account again to go on with them.",
            leftAtSignOut(listOf(entries, LeftOnThisPhone(1, "unfinished form", "unfinished forms"), left(3))),
        )
    }

    @Test
    fun wordsGoIntoTheFieldInPiecesAndEachWordOnlyOnce() {
        fun word(text: String, joins: Boolean = false) = SpokenWord(text, 0.0, 0.0, joins)
        val spoken = SpokenSoFar()
        spoken.take(SpeechUpdate(listOf(word("one"), word("two")), "thr"))
        assertEquals("one", spoken.piece())
        assertEquals("two thr", spoken.rest())
        assertEquals("The last word may still be joined to the next.", "", spoken.piece())
        spoken.take(SpeechUpdate(listOf(word(",", joins = true), word("three")), ""))
        assertEquals("two,", spoken.piece())
        assertEquals("three", spoken.rest())
        assertEquals("one two, three", spoken.whole())

        val twice = SpokenSoFar()
        twice.take(SpeechUpdate(listOf(word("আছে"), word("।.", joins = true), word("আমি")), "যাই। ."))
        assertEquals("আছে।", twice.piece())
        assertEquals("আমি যাই।", twice.rest())
        assertEquals("আছে। আমি যাই।", twice.whole())
    }

    @Test
    fun theLastHalfMinuteOfADictationIsCountedDown() {
        val longest = 4 * 60 * 1000L
        fun after(seconds: Int) = speechSecondsLeft(seconds.toLong() * SPEECH_SAMPLE_RATE, longest)
        assertEquals(listOf(null, null, 30, 1, 0), listOf(0, 209, 210, 239, 240).map(::after))
        assertEquals(
            listOf(SPEECH_MICROPHONE_HELD, "This dictation ends in 1 second. Then tap the microphone to go on.", "Listening — speak now."),
            listOf(speechHintSentence(true, 20), speechHintSentence(false, 1), speechHintSentence(false, null)),
        )
    }

    @Test
    fun aDictationCutOffByAKillIsMarkedNamedByTheTimeItWasSpokenAndSettledOnce() {
        val folder = SpeechKeptFolder(Files.createTempDirectory("speech-cut").toFile())
        val spokenAt = Instant.parse("2026-12-30T23:52:00Z")
        val finished = folder.begin("asha", "hi-IN", spokenAt).apply { write(FloatArray(5 * SPEECH_SAMPLE_RATE)) }.finish()
        assertEquals(SpeechKeptFacts("hi-IN", spokenAt, 5L, cutOff = false), speechKeptFacts(checkNotNull(finished)))

        val killed = File(finished.parentFile, "dictation-mr-IN-${spokenAt.toEpochMilli() + 1}-x.part")
        killed.writeBytes(speechWaveHeader(0) + speechWaveSamples(FloatArray(31 * SPEECH_SAMPLE_RATE)))
        val cut = folder.recordings("asha").last()
        assertEquals(SpeechKeptFacts("mr-IN", spokenAt.plusMillis(1), 31L, cutOff = true), speechKeptFacts(cut))
        assertEquals("A dictation of 31 seconds was not finished.", speechCutOffSentence(31))
        assertTrue("Another account was told of it.", folder.recordings("ravi").isEmpty())

        folder.settle(cut)
        assertEquals(listOf(false, false), folder.recordings("asha").map { speechKeptFacts(it).cutOff })
        assertEquals(listOf(5L, 31L), folder.recordings("asha").map { speechKeptFacts(it).seconds })
    }

    @Test
    fun aKeptRecordingIsReadBackAsItWasSpoken() {
        val wave = speechWaveHeader(8) + sound.map(::speechWaveSamples).reduce(ByteArray::plus)
        assertArrayEquals(floatArrayOf(0f, 0.5f, -0.5f, -1f), speechWaveBlocks(wave, 3).reduce(FloatArray::plus), 0.0001f)
    }
}

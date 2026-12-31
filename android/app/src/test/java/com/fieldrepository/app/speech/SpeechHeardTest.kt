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
import org.junit.Assert.assertTrue
import org.junit.Test

class SpeechHeardTest {
    private val sound = listOf(floatArrayOf(0f, 0.5f), floatArrayOf(-0.5f, -1f))

    @Test
    fun anEmptyResultIsReadOnceMoreAndThenSaidPlainlyWithTheRecordingKept() {
        var readings = 0
        fun hear(first: Result<String>, second: Result<String>, heard: List<FloatArray> = sound): SpeechHeard {
            readings = 0
            return speechHeard(heard, first) {
                readings += 1
                second
            }
        }

        assertEquals(SpeechHeard.Words("नमस्ते", toCheck = false), hear(Result.success(" नमस्ते "), Result.success("")))
        assertEquals("Words at the first reading need no second.", 0, readings)

        assertEquals(SpeechHeard.Words("नमस्ते", toCheck = true), hear(Result.success(" "), Result.success("नमस्ते")))
        assertEquals(1, readings)

        assertEquals(SpeechHeard.NothingUnderstood(sound, null), hear(Result.success(""), Result.success("")))
        assertEquals("The recording was read more than once more.", 1, readings)

        val stopped = Result.failure<String>(IllegalStateException("stopped"))
        assertEquals(SpeechHeard.NothingUnderstood(sound, stopped.exceptionOrNull()), hear(stopped, stopped))
        assertEquals(SpeechHeard.Words("नमस्ते", toCheck = true), hear(stopped, Result.success("नमस्ते")))

        assertEquals(SpeechHeard.NothingRecorded, hear(Result.success(""), Result.success(""), emptyList()))
        assertEquals(0, readings)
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

        assertTrue(speechKeptAtSignOut(1).startsWith("1 recorded dictation stays"))
        assertTrue(speechKeptAtSignOut(2).startsWith("2 recorded dictations stay"))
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

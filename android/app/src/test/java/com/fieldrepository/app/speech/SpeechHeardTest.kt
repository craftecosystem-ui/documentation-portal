package com.fieldrepository.app.speech

import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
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

        assertEquals(SpeechHeard.Words("नमस्ते"), hear(Result.success(" नमस्ते "), Result.success("")))
        assertEquals("Words at the first reading need no second.", 0, readings)

        assertEquals(SpeechHeard.Words("नमस्ते"), hear(Result.success(" "), Result.success("नमस्ते")))
        assertEquals(1, readings)

        assertEquals(SpeechHeard.NothingUnderstood(sound, null), hear(Result.success(""), Result.success("")))
        assertEquals("The recording was read more than once more.", 1, readings)

        val stopped = Result.failure<String>(IllegalStateException("stopped"))
        assertEquals(SpeechHeard.NothingUnderstood(sound, stopped.exceptionOrNull()), hear(stopped, stopped))
        assertEquals(SpeechHeard.Words("नमस्ते"), hear(stopped, Result.success("नमस्ते")))

        assertEquals(SpeechHeard.NothingRecorded, hear(Result.success(""), Result.success(""), emptyList()))
        assertEquals(0, readings)
    }

    @Test
    fun aSavedDictationIsNamedAsEveryOtherFile() {
        val name = speechRecordingName(Instant.parse("2026-12-30T22:42:00Z"))
        assertTrue(name, name.endsWith("_2026-12-31_0412_Dictation_Recording.wav"))
    }

    @Test
    fun theKeptRecordingIsAWaveFileWithEverySample() {
        val file = File.createTempFile("dictation", ".wav")
        writeSpeechWave(sound, file)
        val wave = ByteBuffer.wrap(file.readBytes()).order(ByteOrder.LITTLE_ENDIAN)
        assertTrue(file.delete())
        assertEquals("RIFF", String(wave.array(), 0, 4))
        assertEquals("WAVE", String(wave.array(), 8, 4))
        assertEquals(wave.limit() - 8, wave.getInt(4))
        assertEquals(16_000, wave.getInt(24))
        assertEquals(8, wave.getInt(40))
        assertArrayEquals(
            shortArrayOf(0, 16_384, -16_384, -32_768),
            ShortArray(4) { wave.getShort(44 + it * 2) },
        )
    }
}

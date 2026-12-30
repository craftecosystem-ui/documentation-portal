package com.fieldrepository.app.speech

import com.fieldrepository.app.data.Naming
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.time.Instant

sealed interface SpeechHeard {
    data class Words(val text: String) : SpeechHeard

    data class NothingUnderstood(val sound: List<FloatArray>, val failure: Throwable?) : SpeechHeard

    data object NothingRecorded : SpeechHeard
}

fun speechHeard(
    sound: List<FloatArray>,
    first: Result<String>,
    readAgain: () -> Result<String>,
): SpeechHeard {
    first.getOrNull()?.trim()?.takeIf { it.isNotEmpty() }?.let { return SpeechHeard.Words(it) }
    if (sound.sumOf { it.size } == 0) return SpeechHeard.NothingRecorded
    val again = readAgain()
    again.getOrNull()?.trim()?.takeIf { it.isNotEmpty() }?.let { return SpeechHeard.Words(it) }
    return SpeechHeard.NothingUnderstood(sound, again.exceptionOrNull() ?: first.exceptionOrNull())
}

fun writeSpeechWave(sound: List<FloatArray>, target: File) {
    val bytes = sound.sumOf { it.size } * 2
    val wave = ByteBuffer.allocate(44 + bytes).order(ByteOrder.LITTLE_ENDIAN)
    wave.put("RIFF".toByteArray()).putInt(36 + bytes).put("WAVEfmt ".toByteArray()).putInt(16)
        .putShort(1).putShort(1).putInt(SPEECH_SAMPLE_RATE).putInt(SPEECH_SAMPLE_RATE * 2)
        .putShort(2).putShort(16).put("data".toByteArray()).putInt(bytes)
    sound.forEach { block ->
        block.forEach { wave.putShort((it * 32_768f).toInt().coerceIn(-32_768, 32_767).toShort()) }
    }
    target.writeBytes(wave.array())
}

fun speechRecordingName(at: Instant): String =
    Naming.fileName(what = "Recording", ext = "wav", date = at, time = true, subject = "Dictation")

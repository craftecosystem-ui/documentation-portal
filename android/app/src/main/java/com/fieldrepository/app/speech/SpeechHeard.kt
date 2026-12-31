package com.fieldrepository.app.speech

import com.fieldrepository.app.data.Naming
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.time.Instant
import java.util.Random

sealed interface SpeechHeard {
    data class Words(val text: String, val toCheck: Boolean) : SpeechHeard

    data class NothingUnderstood(val sound: List<FloatArray>, val failure: Throwable?) : SpeechHeard

    data object NothingRecorded : SpeechHeard
}

fun speechHeard(
    sound: List<FloatArray>,
    first: Result<String>,
    readAgain: () -> Result<String>,
): SpeechHeard {
    first.getOrNull()?.trim()?.takeIf { it.isNotEmpty() }?.let { return SpeechHeard.Words(it, toCheck = false) }
    if (sound.sumOf { it.size } == 0) return SpeechHeard.NothingRecorded
    val again = readAgain()
    again.getOrNull()?.trim()?.takeIf { it.isNotEmpty() }?.let { return SpeechHeard.Words(it, toCheck = true) }
    return SpeechHeard.NothingUnderstood(sound, again.exceptionOrNull() ?: first.exceptionOrNull())
}

private const val LEAD_IN_SAMPLES = 4_800

private const val LEAD_IN_LEVEL = 0.001

internal fun speechLeadIn(): FloatArray {
    val soft = Random(1)
    return FloatArray(LEAD_IN_SAMPLES) { (soft.nextGaussian() * LEAD_IN_LEVEL).toFloat() }
}

internal const val SPEECH_WAVE_HEADER_BYTES: Int = 44

internal fun speechWaveHeader(bytes: Int): ByteArray =
    ByteBuffer.allocate(SPEECH_WAVE_HEADER_BYTES).order(ByteOrder.LITTLE_ENDIAN)
        .put("RIFF".toByteArray()).putInt(36 + bytes).put("WAVEfmt ".toByteArray()).putInt(16)
        .putShort(1).putShort(1).putInt(SPEECH_SAMPLE_RATE).putInt(SPEECH_SAMPLE_RATE * 2)
        .putShort(2).putShort(16).put("data".toByteArray()).putInt(bytes)
        .array()

internal fun speechWaveSamples(block: FloatArray): ByteArray {
    val bytes = ByteBuffer.allocate(block.size * 2).order(ByteOrder.LITTLE_ENDIAN)
    block.forEach { bytes.putShort((it * 32_768f).toInt().coerceIn(-32_768, 32_767).toShort()) }
    return bytes.array()
}

internal fun speechWaveBlocks(wave: ByteArray, blockSamples: Int): List<FloatArray> {
    val sound = ByteBuffer.wrap(wave).order(ByteOrder.LITTLE_ENDIAN)
    val samples = (wave.size - SPEECH_WAVE_HEADER_BYTES).coerceAtLeast(0) / 2
    return (0 until samples step blockSamples).map { from ->
        FloatArray(minOf(blockSamples, samples - from)) { sound.getShort(SPEECH_WAVE_HEADER_BYTES + (from + it) * 2) / 32_768f }
    }
}

fun speechRecordingName(at: Instant): String =
    Naming.fileName(what = "Recording", ext = "wav", date = at, time = true, subject = "Dictation")

package com.fieldrepository.app.speech

import com.craftecosystem.speech.SpokenWord
import com.fieldrepository.app.data.Naming
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.time.Instant
import java.util.Random
import kotlin.math.abs
import kotlin.math.sqrt

enum class SpeechDoubt(val sentence: String) {
    SECOND_READING("The phone found these words only at a second reading. Some may be wrong or missing."),
    ENGINE_STOPPED("The speech pack stopped before the end, so the last words are missing."),
    SOUND_LOST("The phone was too busy and lost part of the sound. Some words may be wrong or missing."),
    MICROPHONE_HELD("A call or another app held the microphone for a while. What you said then was not recorded."),
    MICROPHONE_STOPPED("The microphone stopped before you did. What you said after that was not recorded."),
    MICROPHONE_SILENT("For a while, or in short gaps, the microphone gave no sound at all. What you said then was not recorded."),
    LITTLE_WRITTEN("For part of this dictation the phone heard sound but wrote hardly any words. Some may be missing."),
}

data class SpeechReading(val text: String, val failure: Throwable? = null, val words: List<SpokenWord> = emptyList())

sealed interface SpeechHeard {
    data class Words(val text: String, val doubt: SpeechDoubt? = null) : SpeechHeard

    data class NothingUnderstood(val sound: List<FloatArray>, val failure: Throwable?) : SpeechHeard

    data object NothingRecorded : SpeechHeard
}

fun speechHeard(
    sound: List<FloatArray>,
    first: SpeechReading,
    atTheMicrophone: SpeechDoubt? = null,
    readAgain: () -> SpeechReading,
): SpeechHeard {
    first.text.trim().takeIf { it.isNotEmpty() }?.let { text ->
        val words = inTheSound(first.words)
        val doubt = when {
            atTheMicrophone != null -> atTheMicrophone
            first.failure != null -> SpeechDoubt.ENGINE_STOPPED
            microphoneWasSilent(sound) -> SpeechDoubt.MICROPHONE_SILENT
            littleWritten(sound, words) || endUnwritten(sound, words) -> SpeechDoubt.LITTLE_WRITTEN
            else -> null
        }
        return SpeechHeard.Words(text, doubt)
    }
    if (sound.sumOf { it.size } == 0) return SpeechHeard.NothingRecorded
    val again = readAgain()
    again.text.trim().takeIf { it.isNotEmpty() }?.let { return SpeechHeard.Words(it, SpeechDoubt.SECOND_READING) }
    return SpeechHeard.NothingUnderstood(sound, again.failure ?: first.failure)
}

private const val SILENT_SECONDS = 10

private const val HOLE_SAMPLES = 800

private const val HOLES_IN_DOUBT = 3

private const val LEVEL_AT_A_CUT = 0.05f

private const val LEVEL_KEPT = 0.99f

internal fun microphoneWasSilent(sound: List<FloatArray>): Boolean {
    var silent = 0
    var longest = 0
    var torn = 0
    var gated = 0
    var level = 0f
    fun ended() {
        if (silent >= HOLE_SAMPLES) {
            if (level >= LEVEL_AT_A_CUT) torn += 1 else if (silent < SILENT_SECONDS * SPEECH_SAMPLE_RATE) gated += 1
            longest = maxOf(longest, silent)
        }
        silent = 0
    }
    sound.forEach { block ->
        block.forEach { sample ->
            if (sample == 0f) {
                silent += 1
            } else {
                ended()
                level = maxOf(abs(sample), level * LEVEL_KEPT)
            }
        }
    }
    ended()
    return torn >= HOLES_IN_DOUBT || longest >= SILENT_SECONDS * SPEECH_SAMPLE_RATE && gated < HOLES_IN_DOUBT
}

private const val WATCHED_SECONDS = 15.0

private const val FEWEST_WORDS = 5

private const val AFTER_THE_LAST_WORD_SECONDS = 1.0

private const val UNWRITTEN_END_BLOCKS = 8

private const val BROKEN_END_BLOCKS = 5

private fun levels(sound: List<FloatArray>): List<Pair<Double, Double>> {
    var end = 0.0
    return sound.filter { it.isNotEmpty() }.map { block ->
        end += block.size / SPEECH_SAMPLE_RATE.toDouble()
        end to sqrt(block.sumOf { it.toDouble() * it } / block.size)
    }
}

private fun loudFrom(blocks: List<Pair<Double, Double>>, words: List<SpokenWord>): Double? {
    val spoken = blocks.filter { (at, _) -> words.any { at > it.startSeconds && at <= it.endSeconds + 0.1 } }.map { it.second }.sorted()
    return spoken.getOrNull(spoken.size / 2)?.div(2)
}

internal fun endUnwritten(sound: List<FloatArray>, words: List<SpokenWord>): Boolean {
    val end = (words.maxOfOrNull { it.endSeconds } ?: return false) + AFTER_THE_LAST_WORD_SECONDS
    val blocks = levels(sound)
    val loud = loudFrom(blocks, words) ?: return false
    val blockSeconds = blocks.first().first
    val after = blocks.filterIndexed { index, _ -> index * blockSeconds >= end - 1e-9 }.map { (_, level) -> level >= loud }
    val heard = after.count { it }
    val broken = after.lastIndexOf(true) - after.indexOf(true) + 1 > heard
    return heard >= UNWRITTEN_END_BLOCKS || heard >= BROKEN_END_BLOCKS && broken
}

internal fun littleWritten(sound: List<FloatArray>, words: List<SpokenWord>): Boolean {
    if (words.isEmpty()) return false
    val blocks = levels(sound)
    val starts = words.map { it.startSeconds }.sorted()
    val loud = loudFrom(blocks, words) ?: return false
    var heard = 0.0
    val blockSeconds = blocks.first().first
    val loudUntil = blocks.map { (at, level) ->
        if (level >= loud) heard += blockSeconds
        at to heard
    }
    var from = 0
    for ((at, until) in loudUntil) {
        while (until - loudUntil[from].second >= WATCHED_SECONDS) {
            val since = loudUntil[from].first
            if (starts.count { it >= since && it < at } < FEWEST_WORDS) return true
            from += 1
        }
    }
    return false
}

private const val LEAD_IN_SAMPLES = 4_800

private const val LEAD_IN_LEVEL = 0.001

private const val LEAD_IN_SECONDS = LEAD_IN_SAMPLES / SPEECH_SAMPLE_RATE.toDouble()

private fun inTheSound(words: List<SpokenWord>): List<SpokenWord> =
    words.map { it.copy(startSeconds = it.startSeconds - LEAD_IN_SECONDS, endSeconds = it.endSeconds - LEAD_IN_SECONDS) }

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

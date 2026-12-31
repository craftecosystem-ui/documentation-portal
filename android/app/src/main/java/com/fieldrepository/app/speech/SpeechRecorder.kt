package com.fieldrepository.app.speech

import android.annotation.SuppressLint
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.os.Build
import android.os.Process
import android.os.SystemClock
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.fieldrepository.app.data.attempt

const val SPEECH_SAMPLE_RATE: Int = 16_000

private const val WAITING_SAMPLES = 5 * SPEECH_SAMPLE_RATE

private const val BLOCKS_BETWEEN_LOOKS = 10

private const val UNNOTICED_MILLIS = 400L

internal fun speechSoundLost(elapsedMillis: Long, samples: Long): Boolean =
    elapsedMillis - samples * 1000L / SPEECH_SAMPLE_RATE > UNNOTICED_MILLIS + elapsedMillis / 500L

internal interface SpeechSource {
    val held: Boolean get() = false

    fun start(): String?

    fun read(limitMillis: Long, blockSamples: Int, onBlock: (FloatArray) -> Unit): SpeechDoubt?

    fun requestStop()

    fun close()
}

internal class SpeechRecorder : SpeechSource {
    @Volatile private var device: AudioRecord? = null

    @Volatile private var stopping = false

    override var held by mutableStateOf(false)
        private set

    override fun start(): String? {
        close()
        stopping = false
        val smallest = AudioRecord.getMinBufferSize(
            SPEECH_SAMPLE_RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT,
        )
        device = listOf(WAITING_SAMPLES * 2, maxOf(smallest * 4, SPEECH_SAMPLE_RATE * 2)).firstNotNullOfOrNull(::listening)
        return if (device == null) "Couldn't open the microphone. Close other apps that use it and try again." else null
    }

    @SuppressLint("MissingPermission")
    private fun listening(bufferBytes: Int): AudioRecord? {
        val opened = attempt {
            AudioRecord(
                MediaRecorder.AudioSource.VOICE_RECOGNITION,
                SPEECH_SAMPLE_RATE,
                AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT,
                bufferBytes,
            )
        }.getOrNull() ?: return null
        val listening = attempt {
            opened.startRecording()
            opened.recordingState == AudioRecord.RECORDSTATE_RECORDING
        }.getOrDefault(false)
        if (listening) return opened
        val _ = attempt { opened.release() }
        return null
    }

    override fun read(limitMillis: Long, blockSamples: Int, onBlock: (FloatArray) -> Unit): SpeechDoubt? {
        val from = device ?: return null
        val priority = attempt { Process.getThreadPriority(0) }.getOrDefault(Process.THREAD_PRIORITY_DEFAULT)
        val _ = attempt { Process.setThreadPriority(Process.THREAD_PRIORITY_URGENT_AUDIO) }
        try {
            return take(from, limitMillis * SPEECH_SAMPLE_RATE / 1000L, ShortArray(blockSamples), onBlock)
        } finally {
            held = false
            val _ = attempt { Process.setThreadPriority(priority) }
        }
    }

    private fun take(from: AudioRecord, limit: Long, block: ShortArray, onBlock: (FloatArray) -> Unit): SpeechDoubt? {
        var began = 0L
        var taken = 0L
        fun next(mode: Int): Int {
            val read = attempt { from.read(block, 0, block.size, mode) }.getOrDefault(-1)
            if (read <= 0) return read
            if (taken == 0L) began = SystemClock.elapsedRealtime() - read * 1000L / SPEECH_SAMPLE_RATE
            val wanted = minOf(read.toLong(), limit - taken).toInt()
            if (wanted > 0) onBlock(FloatArray(wanted) { block[it] / 32_768f })
            taken += read
            return read
        }
        var doubt: SpeechDoubt? = null
        var blocks = 0
        while (!stopping && taken < limit) {
            if (next(AudioRecord.READ_BLOCKING) <= 0) return if (stopping) doubt else SpeechDoubt.MICROPHONE_STOPPED
            if (blocks++ % BLOCKS_BETWEEN_LOOKS == 0) {
                held = isSilenced(from)
                if (held) doubt = SpeechDoubt.MICROPHONE_HELD
            }
        }
        val waiting = taken + WAITING_SAMPLES
        while (taken < waiting && next(AudioRecord.READ_NON_BLOCKING) > 0) Unit
        val lost = taken > 0L && speechSoundLost(SystemClock.elapsedRealtime() - began, taken)
        return doubt ?: SpeechDoubt.SOUND_LOST.takeIf { lost }
    }

    private fun isSilenced(from: AudioRecord): Boolean =
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q &&
            attempt { from.activeRecordingConfiguration?.isClientSilenced == true }.getOrDefault(false)

    override fun requestStop() {
        stopping = true
    }

    @Synchronized
    override fun close() {
        stopping = true
        val open = device ?: return
        device = null
        val _ = attempt { open.stop() }
        val _ = attempt { open.release() }
    }
}

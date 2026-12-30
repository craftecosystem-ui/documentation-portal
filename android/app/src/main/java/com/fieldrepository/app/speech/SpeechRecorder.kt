package com.fieldrepository.app.speech

import android.annotation.SuppressLint
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import com.fieldrepository.app.data.attempt

const val SPEECH_SAMPLE_RATE: Int = 16_000

internal interface SpeechSource {
    fun start(): String?

    fun read(limitMillis: Long, blockSamples: Int, onBlock: (FloatArray) -> Unit)

    fun requestStop()

    fun close()
}

internal class SpeechRecorder : SpeechSource {
    @Volatile private var device: AudioRecord? = null

    @Volatile private var stopping = false

    @SuppressLint("MissingPermission")
    override fun start(): String? {
        close()
        stopping = false
        val smallest = AudioRecord.getMinBufferSize(
            SPEECH_SAMPLE_RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT,
        )
        val opened = attempt {
            AudioRecord(
                MediaRecorder.AudioSource.VOICE_RECOGNITION,
                SPEECH_SAMPLE_RATE,
                AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT,
                maxOf(smallest * 4, SPEECH_SAMPLE_RATE * 2),
            )
        }.getOrNull()
        val listening = attempt {
            opened?.startRecording()
            opened?.recordingState == AudioRecord.RECORDSTATE_RECORDING
        }.getOrDefault(false)
        if (!listening) {
            val _ = attempt { opened?.release() }
            return "Couldn't open the microphone. Close other apps that use it and try again."
        }
        device = opened
        return null
    }

    override fun read(limitMillis: Long, blockSamples: Int, onBlock: (FloatArray) -> Unit) {
        val from = device ?: return
        val block = ShortArray(blockSamples)
        var left = limitMillis * SPEECH_SAMPLE_RATE / 1000L
        while (!stopping && left > 0L) {
            val read = attempt { from.read(block, 0, block.size) }.getOrDefault(-1)
            if (read <= 0) break
            onBlock(FloatArray(read) { block[it] / 32_768f })
            left -= read
        }
    }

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

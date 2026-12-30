package com.fieldrepository.app.speech

import android.content.Context
import androidx.compose.runtime.mutableStateListOf
import com.fieldrepository.app.data.AppScope
import com.fieldrepository.app.data.attempt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.UUID

private const val SHORTEST_KEPT_SAMPLES = 2 * SPEECH_SAMPLE_RATE

object SpeechKept {
    private val listed = mutableStateListOf<File>()

    val recordings: List<File> get() = listed

    private fun folder(context: Context) = File(context.applicationContext.noBackupFilesDir, "speech-kept")

    internal suspend fun look(context: Context) {
        val found = folder(context).listFiles().orEmpty().filter { it.extension == "wav" }.sortedBy { it.lastModified() }
        withContext(Dispatchers.Main) { listed += found.filter { it !in listed } }
    }

    internal suspend fun keep(context: Context, sound: List<FloatArray>): File? {
        val kept = withContext(Dispatchers.IO) {
            attempt {
                val folder = folder(context)
                check(folder.isDirectory || folder.mkdirs())
                val name = "dictation-${UUID.randomUUID()}"
                val unfinished = File(folder, "$name.part")
                val finished = File(folder, "$name.wav")
                writeSpeechWave(sound, unfinished)
                check(unfinished.renameTo(finished))
                finished
            }.getOrNull()
        }
        if (kept != null) withContext(Dispatchers.Main) { listed += kept }
        return kept
    }

    internal fun keepWhenLeaving(context: Context, sound: List<FloatArray>) {
        if (sound.sumOf { it.size } < SHORTEST_KEPT_SAMPLES) return
        AppScope.io.launch { val _ = keep(context, sound) }
    }

    fun delete(recording: File) {
        val _ = listed.remove(recording)
        AppScope.io.launch { val _ = attempt { recording.delete() } }
    }
}

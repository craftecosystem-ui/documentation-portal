package com.fieldrepository.app.speech

import com.fieldrepository.app.data.attempt
import com.fieldrepository.app.data.receive
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import okhttp3.Call
import okhttp3.Request
import java.io.File
import java.io.FileOutputStream
import java.io.IOException

private const val FETCH_BUFFER = 64 * 1024

internal val SPEECH_FETCH_PAUSES_MILLIS: List<Long> = listOf(2_000L, 8_000L, 20_000L, 60_000L)

internal interface SpeechLine {
    fun online(): Boolean

    fun lost()

    suspend fun untilOnline()

    suspend fun pause(millis: Long)
}

internal fun outOfRoom(failure: Exception): Boolean = failure.message.orEmpty().contains("ENOSPC")

internal suspend fun fetchThroughLosses(line: SpeechLine, kept: () -> Long, fetch: suspend () -> Unit) {
    var failures = 0
    var most = kept()
    while (true) {
        try {
            return fetch()
        } catch (failure: IOException) {
            currentCoroutineContext().ensureActive()
            if (outOfRoom(failure)) throw failure
            if (kept() > most) {
                most = kept()
                failures = 0
            }
            line.lost()
            if (line.online()) {
                val pause = SPEECH_FETCH_PAUSES_MILLIS.getOrNull(failures) ?: throw failure
                failures += 1
                line.pause(pause)
            } else {
                line.untilOnline()
                failures = 0
            }
        }
    }
}

fun speechFileUrl(apiBaseUrl: String, pack: SpeechPack, file: SpeechPackFile): String =
    "${apiBaseUrl.trimEnd('/')}/model-artifacts/${pack.id}/files/${file.packedName}"

internal fun speechRefusal(status: Int): String? = when (status) {
    in 200..299 -> null
    401 -> "You are signed out. Sign in and try again."
    403 -> "Your account may not download speech packs. Ask an admin if you need them."
    404, 503 -> "This speech pack is not available right now. Try again later."
    else -> "The server could not send the speech pack (code $status). Try again later."
}

suspend fun fetchSpeechFile(
    calls: Call.Factory,
    url: String,
    file: SpeechPackFile,
    part: File,
    onKept: (Long) -> Unit,
) {
    if (part.length() > file.packedBytes) {
        val _ = attempt { part.delete() }
    }
    val kept = part.length()
    if (kept == file.packedBytes) return

    val request = Request.Builder().url(url)
    if (kept > 0L) request.header("Range", "bytes=$kept-")
    calls.newCall(request.build()).receive { response ->
        speechRefusal(response.code)?.let { throw SpeechPackProblem(it, forThisAccount = response.code == 403) }
        val resumed = response.code == 206 && response.header("Content-Range").orEmpty().startsWith("bytes $kept-")
        if (response.code == 206 && !resumed) throw SpeechPackProblem(SPEECH_PACK_WRONG_FILE)
        var total = if (resumed) kept else 0L
        response.body.byteStream().use { input ->
            FileOutputStream(part, resumed).use { output ->
                val buffer = ByteArray(FETCH_BUFFER)
                while (true) {
                    currentCoroutineContext().ensureActive()
                    val read = input.read(buffer)
                    if (read < 0) break
                    if (total + read > file.packedBytes) throw SpeechPackProblem(SPEECH_PACK_WRONG_FILE)
                    output.write(buffer, 0, read)
                    total += read
                    onKept(total)
                }
                output.fd.sync()
            }
        }
        if (total != file.packedBytes) throw IOException("the connection closed early")
    }
}

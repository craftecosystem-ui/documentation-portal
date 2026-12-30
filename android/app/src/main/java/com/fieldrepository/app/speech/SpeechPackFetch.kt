package com.fieldrepository.app.speech

import com.fieldrepository.app.data.attempt
import com.fieldrepository.app.data.receive
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import okhttp3.Call
import okhttp3.Request
import java.io.File
import java.io.FileOutputStream

private const val FETCH_BUFFER = 64 * 1024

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
        speechRefusal(response.code)?.let { throw SpeechPackProblem(it) }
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
        if (total != file.packedBytes) throw java.io.IOException("the connection closed early")
    }
}

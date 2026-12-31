package com.fieldrepository.app.questionnaire.data

import com.fieldrepository.app.data.TOO_LARGE_SENTENCE
import com.fieldrepository.app.data.attempt
import com.fieldrepository.app.data.StorageHttp
import com.fieldrepository.app.data.httpRefusalSentence
import com.fieldrepository.app.questionnaire.portal.QuestionnairePortal
import okhttp3.MediaType.Companion.toMediaTypeOrNull
import okhttp3.Request
import okhttp3.RequestBody
import okio.BufferedSink
import okio.source
import retrofit2.HttpException
import java.io.File
import java.io.IOException
import java.io.RandomAccessFile

private val ABANDON_SETTLED = setOf(404, 409, 410, 422)

class QuestionnaireTransport(
    private val api: QuestionnaireApi,
    private val createArtisanCall: suspend (idempotencyKey: String, bodyJson: String) -> String,
    private val v2SwitchedOff: suspend () -> Boolean = { false },
    private val formIdOf: suspend (String) -> String? = { it },
    private val keepRow: suspend (QSession) -> Unit = {},
    private val keepTake: suspend (QRecording) -> Unit = {},
    private val changed: (String) -> Unit = {}
) : SessionTransport {

    private val storage = StorageHttp

    private suspend fun <T> call(block: suspend () -> T): T = try {
        block()
    } catch (http: HttpException) {
        val code = http.code()
        val raw = if (code in 400..499) attempt { http.response()?.errorBody()?.string() }.getOrNull() else null
        val detail = raw?.let { attempt { QuestionnairePortal.json.decodeFromString(QErrorBody.serializer(), it).detail }.getOrNull() }
        if (detail != null && detail.reason == UploadMissing.REASON) throw UploadMissing(detail.message.ifBlank { "The upload is missing from storage." })
        if (code == 404 && v2SwitchedOff()) throw IOException("Questionnaire v2 is switched off on the server", http)
        if (code in 400..499 && code != 408 && code != 429) {
            throw PermanentStepFailure(detail?.message?.ifBlank { null } ?: httpRefusalSentence(code, raw, "The server couldn't accept this. Try again later."), detail?.code)
        }
        throw IOException(httpRefusalSentence(code, null, "Try again in a moment."), http)
    }

    override suspend fun createArtisan(idempotencyKey: String, bodyJson: String): String = call { createArtisanCall(idempotencyKey, bodyJson) }
    override suspend fun createSession(idempotencyKey: String, body: QSessionCreate): QSession {
        val formId = formIdOf(body.questionnaireId) ?: throw IOException("The form has not reached the server yet")
        return call { api.createSession(idempotencyKey, body.copy(questionnaireId = formId)) }.also { keepRow(it); changed(it.id) }
    }
    override suspend fun addRespondents(idempotencyKey: String, sessionId: String, respondents: List<QRespondentInput>): List<QRespondent> =
        call { api.addRespondents(idempotencyKey, sessionId, QRespondentsAdd(respondents)).respondents }.also { changed(sessionId) }
    override suspend fun addParticipant(idempotencyKey: String, sessionId: String, artisanId: String) {
        keepRow(call { api.addParticipant(idempotencyKey, sessionId, QArtisanRef(artisanId)) })
        changed(sessionId)
    }
    override suspend fun patchParticipant(sessionId: String, artisanId: String, patch: QParticipantPatch) {
        call { api.patchParticipant(sessionId, artisanId, patch) }
        changed(sessionId)
    }
    override suspend fun uploadState(clientClipKey: String): QUploadState? = call {
        val response = api.uploadState(clientClipKey)
        when {
            response.isSuccessful -> response.body()
            response.code() == 404 -> null
            else -> throw HttpException(response)
        }
    }
    override suspend fun abandonUpload(clientClipKey: String) {
        val response = api.abandonUpload(QUploadAbandon(clientClipKey))
        val code = response.code()
        if (response.isSuccessful || (code in ABANDON_SETTLED && !(code == 404 && v2SwitchedOff()))) return
        if (code == 401) throw DiscardRefused(QuestionnaireCopy.s("tray.discardedSignIn"))
        if (code == 403) throw DiscardRefused(httpRefusalSentence(code, attempt { response.errorBody()?.string() }.getOrNull(), QuestionnaireCopy.s("tray.discardedSignIn")))
        throw IOException(httpRefusalSentence(code, null, "Try again in a moment."))
    }
    override suspend fun presign(body: QPresignRequest): QPresignResponse = call { api.presign(body) }
    override suspend fun multipartCreate(body: QPresignRequest): QMultipartCreateResponse = call { api.multipartCreate(body) }
    override suspend fun presignParts(objectKey: String, uploadId: String, partNumbers: List<Int>): Map<Int, String> = call {
        api.multipartPresignParts(QMultipartPresignParts(objectKey, uploadId, partNumbers)).urls.mapKeys { it.key.toInt() }
    }
    override suspend fun multipartComplete(objectKey: String, uploadId: String, parts: List<QPartDone>) {
        call { api.multipartComplete(QMultipartComplete(objectKey, uploadId, parts)) }
    }
    override suspend fun complete(idempotencyKey: String, body: QCompleteRequest): QRecording =
        call { api.complete(idempotencyKey, body.wire()) }.also { take -> keepTake(take); take.sessionId?.let(changed) }
    override suspend fun putAnswers(body: QAnswersPut): QAnswersPutResponse =
        call { api.putAnswers(body.wire()).normalised() }.also { body.items.mapNotNull { it.sessionId }.distinct().forEach(changed) }
    override suspend fun finish(sessionId: String) {
        keepRow(call { api.finish(sessionId) })
        changed(sessionId)
    }
    override suspend fun sessionRecordBy(sessionId: String): Pair<Int, String> = call { api.session(sessionId).let { it.version to it.recordBy } }
    override suspend fun patchSession(sessionId: String, body: QSessionPatch) {
        keepRow(call { api.patchSession(sessionId, body) })
        changed(sessionId)
    }

    override suspend fun put(url: String, headers: Map<String, String>, file: File, offset: Long, length: Long, contentType: String): String {
        val body = FileRangeBody(file, offset, length, contentType)
        val request = Request.Builder().url(url).put(body).apply { headers.forEach { (k, v) -> header(k, v) } }.build()
        return storage.send(request).use { response ->
            if (response.code == 403) throw SignedUrlExpired("The upload link expired. Try again.")
            if (response.code == 404) throw UploadMissing("Storage no longer holds this upload.")
            if (response.code in 400..499 && response.code != 408 && response.code != 429) {
                throw PermanentStepFailure(if (response.code == 413) TOO_LARGE_SENTENCE else "Storage refused the upload. Try again.")
            }
            if (!response.isSuccessful) throw IOException("Storage answered ${response.code}")
            response.header("ETag") ?: ""
        }
    }

    private class FileRangeBody(val file: File, val offset: Long, val length: Long, val type: String) : RequestBody() {
        override fun contentType() = type.toMediaTypeOrNull()
        override fun contentLength() = length
        override fun writeTo(sink: BufferedSink) {
            RandomAccessFile(file, "r").use { raf ->
                raf.seek(offset)
                val stream = java.io.FileInputStream(raf.fd)
                stream.source().use { source ->
                    var left = length
                    val buffer = okio.Buffer()
                    while (left > 0) {
                        val read = source.read(buffer, minOf(left, 64L * 1024))
                        if (read == -1L) break
                        sink.write(buffer, read)
                        left -= read
                    }
                }
            }
        }
    }
}

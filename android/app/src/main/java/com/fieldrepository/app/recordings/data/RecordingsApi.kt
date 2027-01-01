package com.fieldrepository.app.recordings.data

import com.fieldrepository.app.transcript.data.TranscriptSummary
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import retrofit2.HttpException
import retrofit2.Response
import retrofit2.http.Body
import retrofit2.http.DELETE
import retrofit2.http.GET
import retrofit2.http.PATCH
import retrofit2.http.POST
import retrofit2.http.Path
import retrofit2.http.Query
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

@Serializable
data class RecordingPerson(val id: String, val name: String? = null, val email: String? = null) {
    val shown: String get() = name?.ifBlank { null } ?: email?.ifBlank { null } ?: "Someone"
}

@Serializable
data class RecordingLanguage(val code: String, val label: String, val detected: Boolean = false) {
    val shown: String get() = if (detected) "$label, detected" else label
}

@Serializable
data class RecordingLink(val type: String, val id: String, val name: String)

@Serializable
data class RecordingShare(val id: String, val name: String? = null, val sharedBy: RecordingPerson? = null)

@Serializable
data class FoundWords(val text: String, val english: String? = null, val startMs: Long? = null)

@Serializable
data class Recording(
    val id: String,
    val title: String,
    val named: Boolean = false,
    val originalFilename: String,
    val mediaType: String,
    val sizeBytes: Long = 0,
    val createdAt: String,
    val removedAt: String? = null,
    val daysLeft: Int? = null,
    val foundIn: FoundWords? = null,
    val uploader: RecordingPerson? = null,
    @SerialName("private") val isPrivate: Boolean = false,
    val mayChange: Boolean = false,
    val language: RecordingLanguage? = null,
    val link: RecordingLink? = null,
    val shares: List<RecordingShare> = emptyList(),
    val transcript: TranscriptSummary? = null,
)

@Serializable
data class RecordingPage(val items: List<Recording> = emptyList(), val total: Int = 0, val page: Int = 1, val pages: Int = 1)

@Serializable
data class AlreadyHere(val id: String, val title: String, val uploader: RecordingPerson? = null)

@Serializable
data class DownloadNote(val who: RecordingPerson? = null, val what: String, val at: String)

@Serializable
data class CheckBody(val sha256: List<String>)

@Serializable
data class CheckAnswer(val items: Map<String, AlreadyHere> = emptyMap())

@Serializable
data class LinkBody(val ids: List<String>, val linkedRecordType: String, val linkedRecordId: String)

@Serializable
data class ShareBody(val userIds: List<String>)

@Serializable
data class RecordingItems(val items: List<Recording> = emptyList())

@Serializable
data class DownloadNotes(val items: List<DownloadNote> = emptyList())

@Serializable
data class RetryBody(val show: String)

@Serializable
data class RetryCount(val count: Int = 0)

object RecordingChange {
    fun title(name: String?): JsonObject = JsonObject(mapOf("title" to (name?.let(::JsonPrimitive) ?: JsonNull)))

    fun isPrivate(on: Boolean): JsonObject = JsonObject(mapOf("private" to JsonPrimitive(on)))
}

interface RecordingsApi {
    @GET("transcribe-recordings")
    suspend fun list(
        @Query("show") show: String,
        @Query("q") q: String?,
        @Query("state") state: String?,
        @Query("page") page: Int,
        @Query("pageSize") pageSize: Int = 20,
    ): RecordingPage

    @POST("transcribe-recordings/check")
    suspend fun check(@Body body: CheckBody): CheckAnswer

    @POST("transcribe-recordings/retry")
    suspend fun retryFailed(@Body body: RetryBody): RetryCount

    @POST("transcribe-recordings/link")
    suspend fun link(@Body body: LinkBody): RecordingItems

    @GET("transcribe-recordings/{id}")
    suspend fun one(@Path("id") id: String): Recording

    @PATCH("transcribe-recordings/{id}")
    suspend fun change(@Path("id") id: String, @Body body: JsonObject): Recording

    @DELETE("transcribe-recordings/{id}")
    suspend fun delete(@Path("id") id: String, @Query("forGood") forGood: Boolean?): Response<Unit>

    @POST("transcribe-recordings/{id}/restore")
    suspend fun restore(@Path("id") id: String): Recording

    @POST("transcribe-recordings/{id}/unlink")
    suspend fun unlink(@Path("id") id: String): Recording

    @POST("transcribe-recordings/{id}/shares")
    suspend fun share(@Path("id") id: String, @Body body: ShareBody): Recording

    @DELETE("transcribe-recordings/{id}/shares/{userId}")
    suspend fun unshare(@Path("id") id: String, @Path("userId") userId: String): Recording

    @GET("transcribe-recordings/{id}/downloads")
    suspend fun downloads(@Path("id") id: String): DownloadNotes

    @GET("users/directory")
    suspend fun people(): List<RecordingPerson>
}

suspend fun RecordingsApi.remove(id: String, forGood: Boolean = false) {
    val answer = delete(id, true.takeIf { forGood })
    if (!answer.isSuccessful) throw HttpException(answer)
}

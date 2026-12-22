package com.fieldrepository.app.themes.data

import android.content.Context
import com.fieldrepository.app.data.ApiClient
import com.fieldrepository.app.data.Naming
import com.fieldrepository.app.data.TokenStore
import com.fieldrepository.app.data.attempt
import com.fieldrepository.app.data.errorBodyObject
import com.fieldrepository.app.data.serverRefusalSentence
import com.fieldrepository.app.data.statusSentence
import com.fieldrepository.app.data.userMessage
import com.fieldrepository.app.explorer.data.ExplorerSaver
import com.fieldrepository.app.questionnaire.data.QuestionnaireExport
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import retrofit2.HttpException

object ThemesClient {
    @Volatile
    private var service: ThemesApi? = null

    fun of(context: Context): ThemesApi {
        service?.let { return it }
        return synchronized(this) {
            service ?: ApiClient.retrofit(TokenStore(context.applicationContext))
                .create(ThemesApi::class.java)
                .also { service = it }
        }
    }
}

data class ThemesRefusal(val code: String?, val message: String, val retryAfterSeconds: Int?, val status: Int?)

fun Throwable.themesRefusal(fallback: String): ThemesRefusal {
    val http = this as? HttpException ?: return ThemesRefusal(null, userMessage(fallback), null, null)
    val raw = attempt { http.response()?.errorBody()?.string() }.getOrNull()
    val body = errorBodyObject(raw)
    val code = ((body?.get("detail") as? JsonObject)?.get("code") as? JsonPrimitive)?.contentOrNull
    val retry = (body?.get("retryAfterSeconds") as? JsonPrimitive)?.intOrNull
    val said = serverRefusalSentence(body)?.trim()?.takeIf { it.isNotEmpty() }
    return ThemesRefusal(code, said ?: statusSentence(http.code()) ?: fallback, retry, http.code())
}

fun Throwable.themesMessage(fallback: String): String {
    val refusal = themesRefusal(fallback)
    val wait = refusal.retryAfterSeconds ?: return refusal.message
    return refusal.message + " " + ThemesText.retryIn(wait)
}

object ThemesExport {
    const val XLSX = "xlsx"
    const val CSV = "csv"

    private fun mimeOf(format: String): String =
        if (format == CSV) "text/csv" else "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"

    private val ENTITY = mapOf("REPOSITORY" to "Dataset", "WORKSHOP" to "Workshop", "DESIGN_WORKSHOP" to "Workshop", "CRAFT" to "Craft")

    suspend fun save(context: Context, api: ThemesApi, codebook: CodebookDetail, format: String): Int? {
        val response = api.export(codebook.id, format)
        if (!response.isSuccessful) throw HttpException(response)
        val body = response.body() ?: throw IllegalStateException(ThemesText.exportFailed)
        val name = QuestionnaireExport.dispositionFileName(response.headers()["Content-Disposition"])
            ?: Naming.exportFilename(ENTITY[codebook.scope], "Themes", format, subject = codebook.title.trim().ifBlank { null })
        val cappedAt = response.headers()["X-Themes-Capped"]?.toIntOrNull()?.takeIf { it > 0 }
        return withContext(Dispatchers.IO) {
            val output = ExplorerSaver.open(context.applicationContext, name, mimeOf(format))
            try {
                body.byteStream().use { input -> input.copyTo(output.stream) }
                output.finish()
                cappedAt
            } catch (failure: Throwable) {
                output.abort()
                throw failure
            } finally {
                body.close()
            }
        }
    }
}

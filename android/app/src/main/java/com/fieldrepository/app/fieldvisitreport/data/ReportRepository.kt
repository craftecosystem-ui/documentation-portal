package com.fieldrepository.app.fieldvisitreport.data

import android.content.Context
import com.fieldrepository.app.data.ApiClient
import com.fieldrepository.app.data.ConnectivityObserver
import com.fieldrepository.app.data.TokenStore
import com.fieldrepository.app.data.attempt
import com.fieldrepository.app.data.httpRefusalSentence
import com.fieldrepository.app.data.userMessage
import java.io.File
import java.io.IOException
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import retrofit2.HttpException

class ReportOffline : IOException("offline")

class ReportRepository internal constructor(
    private val api: ReportApi,
    private val folder: File,
    private val online: () -> Boolean,
) {
    suspend fun page(workshopId: String, cursor: String? = null): ReportPage = api.page(workshopId, cursor)

    suspend fun report(reportId: String): FieldVisitReport = api.report(reportId)

    suspend fun make(workshopId: String, clientKey: String): FieldVisitReport {
        if (!online()) throw ReportOffline()
        return api.make(workshopId, MakeReportBody(clientKey = clientKey))
    }

    suspend fun file(report: FieldVisitReport, format: String, reuse: Boolean = false): File = withContext(Dispatchers.IO) {
        val target = File(folder, fileName(report, format))
        if (reuse && target.isFile && target.length() > 0) return@withContext target
        if (!online()) throw ReportOffline()
        val response = api.download(report.id, format)
        if (!response.isSuccessful) throw HttpException(response)
        val body = response.body() ?: throw IOException("The report came back empty.")
        folder.mkdirs()
        val partial = File(folder, "${target.name}.part")
        try {
            body.use { stream -> partial.outputStream().use { out -> stream.byteStream().copyTo(out) } }
            if (!partial.renameTo(target)) {
                partial.copyTo(target, overwrite = true)
            }
        } finally {
            partial.delete()
        }
        target
    }

    companion object {
        @Volatile
        private var instance: ReportRepository? = null

        fun get(context: Context): ReportRepository =
            instance ?: synchronized(this) { instance ?: create(context.applicationContext).also { instance = it } }

        private fun create(app: Context): ReportRepository = ReportRepository(
            api = ApiClient.retrofit(TokenStore(app)).create(ReportApi::class.java),
            folder = File(app.cacheDir, "field-visit-reports"),
            online = { ConnectivityObserver.isOnline(app) },
        )

        fun clientKey(): String = "android-${UUID.randomUUID()}"

        fun fileName(report: FieldVisitReport, format: String): String {
            val stem = report.fileName?.substringBeforeLast('.')?.takeIf { it.isNotBlank() } ?: report.id
            return "$stem.$format"
        }
    }
}

fun reportFailure(failure: Throwable, fallback: String, offline: String): String = when (failure) {
    is ReportOffline -> offline
    is HttpException -> httpRefusalSentence(failure.code(), errorText(failure), fallback)
    else -> failure.userMessage(fallback)
}

private fun errorText(failure: HttpException): String? =
    attempt { failure.response()?.errorBody()?.string() }.getOrNull()

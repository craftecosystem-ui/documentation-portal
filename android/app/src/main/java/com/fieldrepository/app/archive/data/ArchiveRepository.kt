package com.fieldrepository.app.archive.data

import android.content.Context
import com.fieldrepository.app.analytics.CountedCalls
import com.fieldrepository.app.data.ApiClient
import com.fieldrepository.app.data.ConnectivityObserver
import com.fieldrepository.app.data.TokenStore
import com.fieldrepository.app.data.attempt
import com.fieldrepository.app.data.httpRefusalSentence
import com.fieldrepository.app.data.userMessage
import java.io.File
import java.io.IOException
import java.net.SocketTimeoutException
import java.util.concurrent.TimeUnit
import retrofit2.HttpException

class ArchiveRepository internal constructor(
    private val api: ArchiveApi,
    private val asking: ArchiveApi,
    private val store: ArchiveStore,
    private val online: () -> Boolean,
) {
    @Volatile
    private var known: Boolean? = null

    suspend fun available(): Boolean {
        known?.let { return it }
        return try {
            api.answers(limit = 1)
            true.also { known = it }
        } catch (failure: HttpException) {
            if (failure.code() == 404) false.also { known = it } else true
        } catch (failure: IOException) {
            true
        }
    }

    suspend fun ask(question: String, scope: ArchiveScope): ArchiveAnswer {
        if (!online()) throw ArchiveOffline()
        val ids = scope.ids?.distinct()?.take(ArchiveLimits.MAX_IDS)?.takeIf { it.isNotEmpty() }
        val body = ArchiveAskBody(scope = scope.copy(ids = ids), question = question.trim())
        val answer = try {
            asking.ask(body)
        } catch (failure: SocketTimeoutException) {
            if (failure.message.orEmpty().contains("connect", ignoreCase = true)) throw ArchiveOffline()
            throw ArchiveStillWorking()
        } catch (failure: IOException) {
            throw ArchiveOffline()
        }
        store.keep(answer)
        return answer
    }

    suspend fun answer(id: String): ArchiveRead<ArchiveAnswer> = try {
        val fresh = api.answer(id)
        store.keep(fresh)
        ArchiveRead(fresh, cached = false)
    } catch (failure: IOException) {
        store.answer(id)?.let { ArchiveRead(it, cached = true) } ?: throw failure
    }

    suspend fun page(scopeKind: String? = null, scopeId: String? = null, cursor: String? = null): ArchiveRead<ArchiveAnswerPage> = try {
        val fresh = api.answers(scopeKind = scopeKind, scopeId = scopeId, cursor = cursor, limit = ArchiveLimits.PAGE)
        store.keepPage(scopeKind, scopeId, fresh, appended = cursor != null)
        ArchiveRead(fresh, cached = false)
    } catch (failure: IOException) {
        if (cursor != null) throw failure
        store.page(scopeKind, scopeId)?.let { ArchiveRead(it, cached = true) } ?: throw failure
    }

    suspend fun share(id: String, shared: Boolean): ArchiveAnswer {
        val updated = api.share(id, ArchiveShareBody(shared))
        store.keep(updated)
        return updated
    }

    suspend fun delete(id: String) {
        val response = api.delete(id)
        if (!response.isSuccessful && response.code() != 404) throw HttpException(response)
        store.forget(id)
    }

    companion object {
        @Volatile
        private var instance: ArchiveRepository? = null

        fun get(context: Context): ArchiveRepository =
            instance ?: synchronized(this) { instance ?: create(context.applicationContext).also { instance = it } }

        private fun create(app: Context): ArchiveRepository {
            val tokens = TokenStore(app)
            val retrofit = ApiClient.retrofit(tokens)
            val patient = (retrofit.callFactory() as? CountedCalls)?.let { counted ->
                retrofit.newBuilder()
                    .callFactory(CountedCalls(counted.client.newBuilder().readTimeout(ArchiveLimits.ASK_READ_SECONDS, TimeUnit.SECONDS).build()))
                    .build()
            } ?: retrofit
            return ArchiveRepository(
                api = retrofit.create(ArchiveApi::class.java),
                asking = patient.create(ArchiveApi::class.java),
                store = ArchiveStore(File(app.filesDir, "archive-answers")) { tokens.getUser()?.id },
                online = { ConnectivityObserver.isOnline(app) },
            )
        }
    }
}

fun archiveFailure(failure: Throwable, fallback: String, offline: String): String = when (failure) {
    is ArchiveOffline -> offline
    is HttpException -> httpRefusalSentence(failure.code(), errorText(failure), fallback)
    else -> failure.userMessage(fallback)
}

private fun errorText(failure: HttpException): String? =
    attempt { failure.response()?.errorBody()?.string() }.getOrNull()

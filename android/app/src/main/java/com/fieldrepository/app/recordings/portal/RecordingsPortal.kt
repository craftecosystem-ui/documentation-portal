package com.fieldrepository.app.recordings.portal

import android.content.Context
import com.fieldrepository.app.data.ApiClient
import com.fieldrepository.app.data.FieldRepository
import com.fieldrepository.app.data.PendingMedia
import com.fieldrepository.app.data.TokenStore
import com.fieldrepository.app.recordings.data.RecordingsApi

object RecordingsPortal {
    @Volatile
    private var service: RecordingsApi? = null

    fun api(context: Context): RecordingsApi {
        service?.let { return it }
        return synchronized(this) {
            service ?: ApiClient.retrofit(TokenStore(context.applicationContext))
                .create(RecordingsApi::class.java)
                .also { service = it }
        }
    }

    fun userId(context: Context): String? = TokenStore(context.applicationContext).getUser()?.id

    suspend fun queue(context: Context, media: PendingMedia) {
        val tokens = TokenStore(context.applicationContext)
        FieldRepository(ApiClient.create(tokens), tokens).queueRecording(context.applicationContext, media)
    }
}

package com.fieldrepository.app.analytics

import kotlinx.coroutines.asContextElement
import kotlinx.coroutines.withContext
import okhttp3.Call
import okhttp3.OkHttpClient
import okhttp3.Request

internal object QueuedSend

private val sendingQueued = ThreadLocal<Boolean>()

suspend fun <T> sendQueued(block: suspend () -> T): T =
    withContext(sendingQueued.asContextElement(true)) { block() }

class CountedCalls(val client: OkHttpClient) : Call.Factory {
    override fun newCall(request: Request): Call =
        client.newCall(
            if (sendingQueued.get() == true) request.newBuilder().tag(QueuedSend::class.java, QueuedSend).build() else request
        )
}

package com.fieldrepository.app.data

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import kotlinx.coroutines.suspendCancellableCoroutine
import okhttp3.Call
import okhttp3.Callback
import okhttp3.Dispatcher
import okhttp3.OkHttpClient
import okhttp3.Response
import java.io.IOException
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

const val STORAGE_STALL_SECONDS = 60L

private const val STORAGE_CONNECT_SECONDS = 30L

private const val STORAGE_CALLS_PER_HOST = 8

object StorageHttp {
    val client: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .dispatcher(Dispatcher().apply { maxRequestsPerHost = STORAGE_CALLS_PER_HOST })
            .retryOnConnectionFailure(true)
            .connectTimeout(STORAGE_CONNECT_SECONDS, TimeUnit.SECONDS)
            .writeTimeout(STORAGE_STALL_SECONDS, TimeUnit.SECONDS)
            .readTimeout(STORAGE_STALL_SECONDS, TimeUnit.SECONDS)
            .build()
    }

    private val following = AtomicBoolean(false)

    fun followDefaultNetwork(context: Context) {
        if (!following.compareAndSet(false, true)) return
        val registered = attempt {
            val manager = context.applicationContext.getSystemService(ConnectivityManager::class.java)
            manager?.registerDefaultNetworkCallback(object : ConnectivityManager.NetworkCallback() {
                private var current: Network? = null

                override fun onAvailable(network: Network) {
                    val previous = current
                    current = network
                    if (previous != null && previous != network) restartUploads()
                }
            })
        }
        if (registered.isFailure) following.set(false)
    }

    private fun restartUploads() {
        client.dispatcher.runningCalls().filter { it.request().method == "PUT" }.forEach { it.cancel() }
        client.connectionPool.evictAll()
    }
}

suspend fun Call.await(): Response {
    val call = this
    return suspendCancellableCoroutine { continuation ->
        continuation.invokeOnCancellation { val _ = attempt { call.cancel() } }
        call.enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) {
                if (continuation.isActive) continuation.resumeWithException(e)
            }

            override fun onResponse(call: Call, response: Response) {
                if (continuation.isActive) continuation.resume(response) else response.close()
            }
        })
    }
}

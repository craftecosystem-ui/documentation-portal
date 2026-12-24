package com.fieldrepository.app.data

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import okhttp3.Call
import okhttp3.Callback
import okhttp3.ConnectionPool
import okhttp3.Dispatcher
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

const val STORAGE_STALL_SECONDS = 60L

private const val STORAGE_CONNECT_SECONDS = 30L

private const val STORAGE_CALLS_PER_HOST = 8

object StorageHttp : Call.Factory {
    private val base: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .dispatcher(storageDispatcher())
            .retryOnConnectionFailure(true)
            .connectTimeout(STORAGE_CONNECT_SECONDS, TimeUnit.SECONDS)
            .writeTimeout(STORAGE_STALL_SECONDS, TimeUnit.SECONDS)
            .readTimeout(STORAGE_STALL_SECONDS, TimeUnit.SECONDS)
            .build()
    }

    private val bound = ConcurrentHashMap<Network, OkHttpClient>()

    @Volatile
    private var current: Network? = null

    private val following = AtomicBoolean(false)

    override fun newCall(request: Request): Call = (current?.let(::boundTo) ?: base).newCall(request)

    private fun boundTo(network: Network): OkHttpClient = bound.computeIfAbsent(network) {
        base.newBuilder()
            .dispatcher(storageDispatcher())
            .connectionPool(ConnectionPool())
            .socketFactory(network.socketFactory)
            .dns { host -> network.getAllByName(host).toList() }
            .build()
    }

    fun followDefaultNetwork(context: Context) {
        if (!following.compareAndSet(false, true)) return
        val registered = attempt {
            val manager = checkNotNull(context.applicationContext.getSystemService(ConnectivityManager::class.java))
            current = manager.activeNetwork
            manager.registerDefaultNetworkCallback(object : ConnectivityManager.NetworkCallback() {
                override fun onAvailable(network: Network) {
                    current = network
                }

                override fun onLost(network: Network) = lost(network)
            })
            manager.registerNetworkCallback(
                NetworkRequest.Builder().removeCapability(NetworkCapabilities.NET_CAPABILITY_NOT_VPN).build(),
                object : ConnectivityManager.NetworkCallback() {
                    override fun onLost(network: Network) = lost(network)
                }
            )
        }
        if (registered.isFailure) following.set(false)
    }

    private fun lost(network: Network) {
        if (current == network) current = null
        bound.remove(network)?.let { gone ->
            gone.dispatcher.cancelAll()
            gone.connectionPool.evictAll()
        }
        base.connectionPool.evictAll()
    }
}

private fun storageDispatcher() = Dispatcher().apply { maxRequestsPerHost = STORAGE_CALLS_PER_HOST }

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

suspend fun <T> cancelOnStop(cancel: () -> Unit, block: suspend () -> T): T = coroutineScope {
    val finished = AtomicBoolean(false)
    val watch = launch(start = CoroutineStart.UNDISPATCHED) {
        try {
            awaitCancellation()
        } finally {
            if (!finished.get()) cancel()
        }
    }
    try {
        block()
    } catch (failed: IOException) {
        coroutineContext.ensureActive()
        throw failed
    } finally {
        finished.set(true)
        watch.cancel()
    }
}

suspend fun <T> Call.receive(read: suspend (Response) -> T): T = cancelOnStop({ cancel() }) { await().use { read(it) } }

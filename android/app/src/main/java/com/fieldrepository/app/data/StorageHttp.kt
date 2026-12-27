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
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.Call
import okhttp3.Callback
import okhttp3.ConnectionPool
import okhttp3.Dispatcher
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody
import okhttp3.Response
import okio.Buffer
import okio.BufferedSink
import okio.ForwardingSink
import okio.buffer
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

const val STORAGE_STALL_SECONDS = 60L

private const val STORAGE_CONNECT_SECONDS = 30L

private const val STORAGE_CALLS_PER_HOST = 8

private const val NETWORK_CHANGE_NOTICE_MS = 1_000L

private const val NETWORK_REPLACEMENT_WAIT_MS = 5_000L

private const val NETWORK_MOVES_PER_SEND = 3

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

    private val current = MutableStateFlow<Network?>(null)

    private val metered = ConcurrentHashMap.newKeySet<Network>()

    private val sending = ConcurrentHashMap.newKeySet<SendingBody>()

    private val following = AtomicBoolean(false)

    override fun newCall(request: Request): Call = callOn(current.value, request)

    private fun callOn(network: Network?, request: Request): Call = (network?.let(::boundTo) ?: base).newCall(request)

    suspend fun send(request: Request): Response {
        val payload = request.body ?: return newCall(request).await()
        var moves = 0
        while (true) {
            val network = current.value
            val body = SendingBody(payload, network, movable = moves < NETWORK_MOVES_PER_SEND)
            val call = callOn(network, request.newBuilder().method(request.method, body).build())
            body.stop = call::cancel
            sending.add(body)
            try {
                return call.await()
            } catch (failed: IOException) {
                if (!body.movable || !replaced(network)) throw failed
                moves++
            } finally {
                sending.remove(body)
            }
        }
    }

    private suspend fun replaced(network: Network?): Boolean {
        if (network == null) return false
        withTimeoutOrNull(NETWORK_CHANGE_NOTICE_MS) { current.first { it != network } }
        if (current.value == network) return false
        return withTimeoutOrNull(NETWORK_REPLACEMENT_WAIT_MS) { current.first { it != null } } != null
    }

    private fun leaveMetered(unmetered: Network) {
        sending
            .filter { body -> body.network?.let { it != unmetered && it in metered } == true && body.movable && body.barelyStarted() }
            .forEach { it.stop() }
    }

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
            current.value = manager.activeNetwork
            manager.registerDefaultNetworkCallback(object : ConnectivityManager.NetworkCallback() {
                override fun onAvailable(network: Network) {
                    current.value = network
                }

                override fun onCapabilitiesChanged(network: Network, capabilities: NetworkCapabilities) {
                    if (!capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED)) {
                        metered.add(network)
                        return
                    }
                    metered.remove(network)
                    if (capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)) leaveMetered(network)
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
        current.compareAndSet(network, null)
        metered.remove(network)
        bound.remove(network)?.let { gone ->
            gone.dispatcher.cancelAll()
            gone.connectionPool.evictAll()
        }
        base.connectionPool.evictAll()
    }
}

private class SendingBody(private val payload: RequestBody, val network: Network?, val movable: Boolean) : RequestBody() {
    @Volatile
    var stop: () -> Unit = {}

    @Volatile
    private var sent = 0L

    fun barelyStarted(): Boolean = sent * 2 < contentLength()

    override fun contentType() = payload.contentType()

    override fun contentLength() = payload.contentLength()

    override fun writeTo(sink: BufferedSink) {
        sent = 0L
        val counted = object : ForwardingSink(sink) {
            override fun write(source: Buffer, byteCount: Long) {
                super.write(source, byteCount)
                sent += byteCount
            }
        }.buffer()
        payload.writeTo(counted)
        counted.flush()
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

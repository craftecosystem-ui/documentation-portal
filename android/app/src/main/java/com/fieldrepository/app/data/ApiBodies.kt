package com.fieldrepository.app.data

import okhttp3.Call
import okhttp3.Interceptor
import okhttp3.ResponseBody
import retrofit2.Response
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.io.OutputStream

private const val BODY_BUFFER_BYTES = 64 * 1024

private class IssuingCall(val call: Call)

fun issuingCallInterceptor(): Interceptor = Interceptor { chain ->
    chain.proceed(chain.request().newBuilder().tag(IssuingCall::class.java, IssuingCall(chain.call())).build())
}

fun Response<*>.cancelCall() {
    raw().request.tag(IssuingCall::class.java)?.call?.cancel()
}

private suspend fun <T> Response<ResponseBody>.readBody(read: (ResponseBody) -> T): T {
    val body = body() ?: throw IOException("The download didn't finish. Try again.")
    return cancelOnStop({ cancelCall() }) { body.use(read) }
}

suspend fun Response<ResponseBody>.copyBodyTo(sink: OutputStream) {
    readBody { it.byteStream().copyTo(sink, BODY_BUFFER_BYTES) }
}

suspend fun Response<ResponseBody>.saveBodyTo(file: File) = FileOutputStream(file).use { copyBodyTo(it) }

suspend fun Response<ResponseBody>.bodyBytes(): ByteArray = readBody { it.bytes() }

package com.fieldrepository.app.data

import java.io.IOException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import retrofit2.HttpException

object UploadTrouble {
    private val held = MutableStateFlow<String?>(null)
    val reason: StateFlow<String?> = held.asStateFlow()

    fun met(cause: Throwable) {
        held.value = sentence(cause)
    }

    fun clear() {
        held.value = null
    }

    fun sentence(cause: Throwable): String = "Not sent yet: " + why(cause) + " It tries again by itself."

    private fun why(cause: Throwable): String = when (cause) {
        is HttpException -> when (cause.code()) {
            408, 425 -> "the server took too long to answer."
            429 -> "the server asks for a pause."
            in 500..599 -> "the server has a fault of its own (${cause.code()})."
            else -> "the server answered ${cause.code()}."
        }
        is UnknownHostException -> "the server's address could not be found."
        is SocketTimeoutException -> "the connection is too slow or broke off."
        is IOException -> "the connection broke off."
        else -> "the upload stopped."
    }
}

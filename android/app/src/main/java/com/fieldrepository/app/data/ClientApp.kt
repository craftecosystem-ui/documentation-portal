package com.fieldrepository.app.data

import com.fieldrepository.app.BuildConfig
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.Interceptor

const val CLIENT_APP_HEADER: String = "X-Client-App"

const val CLIENT_APP_NAME: String = "android"

fun clientAppInterceptor(
    apiBase: HttpUrl? = BuildConfig.DEFAULT_API_BASE_URL.toHttpUrlOrNull()
): Interceptor = Interceptor { chain ->
    val request = chain.request()
    val url = request.url
    val toApi = apiBase != null && url.scheme == apiBase.scheme && url.host == apiBase.host &&
        url.port == apiBase.port && url.encodedPath.startsWith(apiBase.encodedPath)
    chain.proceed(
        if (toApi && request.header(CLIENT_APP_HEADER) == null) {
            request.newBuilder().header(CLIENT_APP_HEADER, CLIENT_APP_NAME).build()
        } else {
            request
        }
    )
}

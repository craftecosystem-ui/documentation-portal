package com.fieldrepository.app.data

import retrofit2.converter.kotlinx.serialization.asConverterFactory
import kotlinx.coroutines.runBlocking
import okhttp3.HttpUrl
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import retrofit2.Retrofit

class QuestionnaireScopeTest {

    private val sent = mutableListOf<HttpUrl>()

    private val onePageOfMany = """
        {"items":[{"id":"iv1","title":"Sitting one","createdAt":"2026-09-01T00:00:00Z"}],
         "total":137,"page":1,"pageSize":100,"pages":2}
    """.trimIndent()

    private fun api(): FieldRepositoryApi {
        val client = OkHttpClient.Builder()
            .addInterceptor(Interceptor { chain ->
                sent += chain.request().url
                Response.Builder()
                    .request(chain.request())
                    .protocol(Protocol.HTTP_1_1)
                    .code(200)
                    .message("OK")
                    .body(onePageOfMany.toResponseBody("application/json".toMediaType()))
                    .build()
            })
            .build()
        return Retrofit.Builder()
            .baseUrl("https://field-repository.invalid/api/")
            .client(client)
            .addConverterFactory(ApiClient.json.asConverterFactory("application/json".toMediaType()))
            .build()
            .create(FieldRepositoryApi::class.java)
    }

    private fun repository(api: FieldRepositoryApi): FieldRepository =
        FieldRepository(api, unopenedTokenStore())

    private fun onlyRequest(): HttpUrl {
        assertEquals("expected exactly one request, got $sent", 1, sent.size)
        return sent.first()
    }

    @Test
    fun `the chosen workshops ride onto the interviews request`() {
        runBlocking { repository(api()).interviews(listOf("w2", "w1")) }

        val url = onlyRequest()
        assertEquals("/api/questionnaire/interviews", url.encodedPath)
        assertEquals("w2,w1", url.queryParameter("workshopIds"))
        assertEquals("100", url.queryParameter("pageSize"))
    }

    @Test
    fun `no scope sends no workshop parameter at all`() {
        val api = api()
        runBlocking {
            repository(api).interviews(EVERY_WORKSHOP)
            repository(api).interviews(emptyList())
            repository(api).interviews(listOf("", "   "))
        }

        assertEquals(3, sent.size)
        sent.forEach { url ->
            assertNull("workshopIds must be absent, not empty: $url", url.queryParameter("workshopIds"))
            assertNull("workshopId must be absent, not empty: $url", url.queryParameter("workshopId"))
        }
    }

    @Test
    fun `the sibling lookup asks by artisan and never by workshop`() {
        runBlocking { repository(api()).interviewsForArtisan("a1") }

        val url = onlyRequest()
        assertEquals("a1", url.queryParameter("artisanId"))
        assertNull(url.queryParameter("workshopIds"))
        assertNull(url.queryParameter("workshopId"))
    }
}

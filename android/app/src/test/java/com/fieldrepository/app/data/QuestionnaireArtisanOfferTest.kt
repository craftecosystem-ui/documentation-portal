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
import org.junit.Assert.assertTrue
import org.junit.Test
import retrofit2.Retrofit

class QuestionnaireArtisanOfferTest {

    private val sent = mutableListOf<HttpUrl>()

    private fun pageBody(page: Int): String {
        val first = (page - 1) * 2 + 1
        val ids = listOf(first, first + 1).filter { it <= 7 }
        val items = ids.joinToString(",") { """{"id":"a$it","name":"Artisan $it","place":"Bhuj","status":"APPROVED"}""" }
        return """{"items":[$items],"total":7,"page":$page,"pageSize":2,"pages":4}"""
    }

    private fun api(): FieldRepositoryApi {
        val client = OkHttpClient.Builder()
            .addInterceptor(Interceptor { chain ->
                val url = chain.request().url
                synchronized(sent) { sent += url }
                val page = url.queryParameter("page")?.toIntOrNull() ?: 1
                Response.Builder()
                    .request(chain.request())
                    .protocol(Protocol.HTTP_1_1)
                    .code(200)
                    .message("OK")
                    .body(pageBody(page).toResponseBody("application/json".toMediaType()))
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

    @Test
    fun `the picker's budget walks the pages and concatenates them in server order`() {
        val page = runBlocking { repository(api()).artisansPage(listOf("w1"), pageBudget = ARTISAN_PAGE_BUDGET) }

        assertEquals(listOf("a1", "a2", "a3", "a4", "a5", "a6", "a7"), page.items.map { it.id })
        assertEquals("a1", page.items.first().id)
        assertEquals("a7", page.items.last().id)
    }

    @Test
    fun `every page after the first asks for its own page number, and page one is not asked twice`() {
        runBlocking { repository(api()).artisansPage(listOf("w1"), pageBudget = ARTISAN_PAGE_BUDGET) }

        val pages = sent.mapNotNull { it.queryParameter("page")?.toIntOrNull() }.sorted()
        assertEquals(listOf(1, 2, 3, 4), pages)
        assertTrue("every request carries the scope", sent.all { it.queryParameter("workshopIds") == "w1" })
    }
}

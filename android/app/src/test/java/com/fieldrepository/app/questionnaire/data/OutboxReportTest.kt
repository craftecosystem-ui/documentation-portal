package com.fieldrepository.app.questionnaire.data

import com.fieldrepository.app.questionnaire.QFeature
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.time.Instant
import java.util.UUID

class OutboxReportTest {
    @get:Rule val tmp = TemporaryFolder()

    @After fun reset() = OutboxReport.detach()

    private val now = Instant.parse("2026-11-16T05:00:00Z")
    private fun body(key: String) = QSessionCreate(clientKey = key, questionnaireId = "q", sessionDate = "2026-11-16", startedAt = now.toString(), participants = listOf(QArtisanRef("a1")))

    @QFeature("B38")
    @Test fun `every request through the app-version interceptor carries the outbox headers`() = runBlocking {
        val outbox = SessionOutbox(InMemorySessionUnitStore(), clock = { now })
        outbox.startSession(body("c-1"), "u1")
        outbox.addClip("c-1", testClip(tmp.newFolder(), "k1", 200, "2026-11-13T05:12:00Z", listOf("a1")))
        OutboxReport.attach("install-1") { outbox.snapshot() }
        val seen = mutableListOf<Request>()
        val client = OkHttpClient.Builder()
            .addInterceptor(ClientClock.interceptor(appVersion = "0.0.7", versionCode = 45))
            .addInterceptor { chain ->
                seen += chain.request()
                Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1).code(200).message("OK").body("{}".toResponseBody()).build()
            }
            .build()
        client.newCall(Request.Builder().url("http://localhost/api/questionnaire/config").build()).execute().close()
        val first = seen.last()
        assertEquals("install-1", first.header("X-Install-Id"))
        assertEquals("1", first.header("X-Outbox-Pending"))
        assertEquals("0", first.header("X-Outbox-Failed"))
        assertEquals("2026-11-13T05:12:00Z", first.header("X-Outbox-Oldest"))
        assertEquals("0.0.7", first.header("X-App-Version"))
        outbox.sync(FakeSessionTransport(), "u1")
        client.newCall(Request.Builder().url("http://localhost/api/questionnaire/config").build()).execute().close()
        assertEquals("0", seen.last().header("X-Outbox-Pending"))
        assertNull(seen.last().header("X-Outbox-Oldest"))
        OutboxReport.detach()
        client.newCall(Request.Builder().url("http://localhost/api/questionnaire/config").build()).execute().close()
        assertNull(seen.last().header("X-Install-Id"))
        assertEquals("0.0.7", seen.last().header("X-App-Version"))
    }
}

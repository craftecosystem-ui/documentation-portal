package com.fieldrepository.app.data

import com.fieldrepository.app.questionnaire.data.*
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import retrofit2.HttpException
import java.lang.reflect.Proxy
import java.time.Instant

class BackendContractTest {
    @get:Rule val tmp = TemporaryFolder()
    private val t0 = Instant.parse("2026-07-01T10:00:00Z")

    @Test fun `every request names the platform beside the build number and the version name`() {
        var seen: Request? = null
        val client = OkHttpClient.Builder()
            .addInterceptor(ClientClock.interceptor(appVersion = "0.0.1", versionCode = 31))
            .addInterceptor { chain ->
                seen = chain.request()
                Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1).code(200).message("OK").body("{}".toResponseBody()).build()
            }
            .build()
        client.newCall(Request.Builder().url("http://localhost/api/questionnaire/config").build()).execute().close()
        assertEquals("android", seen!!.header("X-App-Platform"))
        assertEquals("31", seen.header("X-App-Version-Code"))
        assertEquals("0.0.1", seen.header("X-App-Version"))
    }

    private suspend fun outbox(size: Int, threshold: Long = 1000): SessionOutbox {
        val outbox = SessionOutbox(InMemorySessionUnitStore(), clock = { t0 }, multipartThresholdBytes = threshold, defaultPartSize = FakeSessionTransport.PART)
        outbox.startSession(QSessionCreate(clientKey = "c", questionnaireId = "q", sessionDate = "2026-07-01", startedAt = t0.toString(), participants = listOf(QArtisanRef("a1"))), "u1")
        outbox.addClip("c", testClip(tmp.newFolder(), "k1", size, "2026-07-01T10:01:00Z", listOf("a1")))
        return outbox
    }

    @Test fun `a closed multipart intent is completed, not uploaded again`() = runBlocking {
        val box = outbox(size = 3 * FakeSessionTransport.PART.toInt())
        val fake = FakeSessionTransport()
        val server = object : SessionTransport by fake {
            override suspend fun multipartCreate(body: QPresignRequest) =
                ApiClient.json.decodeFromString(QMultipartCreateResponse.serializer(), """{"objectKey":"media/u/k1/x.m4a","closed":true}""")
        }
        box.sync(server, "u1")
        assertEquals(0L, fake.bytesPut)
        assertTrue(fake.calls.contains("complete:k1"))
    }

    @Test fun `UPLOAD_MISSING from complete uploads the take again and never drops it`() = runBlocking {
        val box = outbox(size = 100)
        val fake = FakeSessionTransport()
        var missing = true
        val server = object : SessionTransport by fake {
            override suspend fun complete(idempotencyKey: String, body: QCompleteRequest): QRecording {
                if (missing) { missing = false; throw UploadMissing("No bytes in storage.") }
                return fake.complete(idempotencyKey, body)
            }
        }
        box.sync(server, "u1")
        val waiting = box.unit("c")!!.steps.single { it.kind == StepKind.CLIP }
        assertEquals("not dropped, not refused", StepState.PENDING, waiting.state)
        assertFalse("uploads again", waiting.clip!!.uploaded)
        box.sync(server, "u1")
        assertEquals(200L, fake.bytesPut)
        assertTrue(fake.calls.contains("complete:k1"))
    }

    @Test fun `the transport reads UPLOAD_MISSING off a 404`() = runBlocking {
        val body = """{"detail":{"code":"NOT_FOUND","message":"The upload is not in storage.","reason":"UPLOAD_MISSING","retry":true}}"""
        val api = Proxy.newProxyInstance(QuestionnaireApi::class.java.classLoader, arrayOf(QuestionnaireApi::class.java)) { _, _, _ ->
            throw HttpException(retrofit2.Response.error<Any>(404, body.toResponseBody()))
        } as QuestionnaireApi
        val transport = QuestionnaireTransport(api, { _, _ -> "" }, v2SwitchedOff = { false })
        val failure = runCatching {
            transport.complete("k", QCompleteRequest(objectKey = "o", clientClipKey = "k1", linkedRecordId = "s1", recording = QCompleteRecording(deviceCapturedAt = "x")))
        }.exceptionOrNull()
        assertTrue(failure is UploadMissing)
    }
}

package com.fieldrepository.app.data

import com.fieldrepository.app.questionnaire.data.OfflineRows
import com.fieldrepository.app.questionnaire.data.QCompleteRecording
import com.fieldrepository.app.questionnaire.data.QCompleteRequest
import com.fieldrepository.app.questionnaire.data.QRespondentInput
import com.fieldrepository.app.questionnaire.data.QSession
import com.fieldrepository.app.questionnaire.data.QuestionnaireApi
import com.fieldrepository.app.questionnaire.data.QuestionnaireFilters
import com.fieldrepository.app.questionnaire.data.QuestionnaireReads
import com.fieldrepository.app.questionnaire.data.QuestionnaireTransport
import com.sun.net.httpserver.HttpServer
import kotlinx.coroutines.runBlocking
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import retrofit2.Retrofit
import retrofit2.converter.kotlinx.serialization.asConverterFactory
import java.net.InetSocketAddress
import java.nio.file.Files
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

class StoredQuestionnaireTest {
    private val dir = Files.createTempDirectory("stored-questionnaire").toFile()
    private val answers = ConcurrentHashMap<String, String>()
    private val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0).apply {
        createContext("/") { exchange ->
            val _ = exchange.requestBody.use { it.readBytes() }
            val body = answers["${exchange.requestMethod} ${exchange.requestURI.path.removePrefix("/api/").removePrefix("questionnaire/")}"]
            val bytes = (body ?: """{"detail":"none"}""").toByteArray()
            exchange.responseHeaders.add("Content-Type", "application/json")
            exchange.responseHeaders.add("Cache-Control", "no-store")
            exchange.sendResponseHeaders(if (body == null) 404 else 200, bytes.size.toLong())
            exchange.responseBody.use { it.write(bytes) }
        }
        start()
    }
    private val client = OfflineReadCache.install(
        OkHttpClient.Builder().connectTimeout(2, TimeUnit.SECONDS).retryOnConnectionFailure(false),
        dir.resolve("answers")
    ).build()
    private val api = Retrofit.Builder().baseUrl("http://127.0.0.1:${server.address.port}/api/").client(client)
        .addConverterFactory(ApiClient.json.asConverterFactory("application/json".toMediaType()))
        .build().create(QuestionnaireApi::class.java)
    private val rows = OfflineRows(dir.resolve("rows"), { "u1" })
    private val reads = QuestionnaireReads(api, rows)
    private val changed = linkedSetOf<String>()
    private val transport = QuestionnaireTransport(
        api, { _, _ -> "" },
        keepRow = { rows.keepSessions(listOf(it)) },
        keepTake = { rows.keepRecordings(listOf(it)) },
        changed = { changed += it }
    )
    private val all = QuestionnaireFilters()

    private fun session(id: String, day: Int, version: Int = 1, state: String = "OPEN", title: String = id) =
        """{"id":"$id","version":$version,"title":"$title","sessionDate":"2026-12-$day","state":"$state","participants":[]}"""

    private fun take(id: String, hour: Int) = """{"id":"$id","sessionId":"s1","capturedAt":"2026-12-31T$hour:00:00Z"}"""

    private fun page(vararg items: String) = """{"items":[${items.joinToString(",")}],"totals":{"all":${items.size}}}"""

    private fun netGoes() {
        server.stop(0)
        client.connectionPool.evictAll()
    }

    @After
    fun cleanUp() {
        val _ = runCatching { server.stop(0) }
        runBlocking { OfflineReadCache.clear().join() }
        client.dispatcher.executorService.shutdown()
        client.connectionPool.evictAll()
        dir.deleteRecursively()
    }

    @Test
    fun aSessionMadeOrFinishedAfterTheListWasReadStandsThereWithoutANet() = runBlocking {
        answers["GET sessions"] = page(session("s2", 30), session("s1", 29))
        assertFalse(reads.sessionsPage(all).offline)
        answers["POST sessions/s1/finish"] = session("s1", 29, version = 2, state = "CLOSED", title = "finished")
        transport.finish("s1")
        val made = ApiClient.json.decodeFromString(QSession.serializer(), session("s3", 31))
        rows.keepSessions(listOf(made))
        netGoes()
        val shown = reads.sessionsPage(all)
        assertEquals("the new one joins the stored ones, each once", listOf("s3", "s2", "s1"), shown.items.map { it.id })
        assertEquals("the newer row wins", listOf("finished", "CLOSED"), shown.items.last().let { listOf(it.title, it.state) })
        assertTrue("the page says that it is offline", shown.offline)
        assertEquals("the stored count of two is not shown for three", null, shown.totals)
    }

    @Test
    fun whatTheServerNoLongerHasDoesNotComeBackThroughTheJoin() = runBlocking {
        answers["GET sessions"] = page(session("s3", 31), session("s2", 30), session("s1", 29))
        reads.sessionsPage(all)
        answers["GET sessions"] = page(session("s3", 31, version = 2, title = "renamed"), session("s1", 29))
        reads.sessionsPage(all)
        netGoes()
        assertEquals(listOf("renamed", "s1"), reads.sessionsPage(all).items.map { it.title })
        rows.keepSessions(listOf(ApiClient.json.decodeFromString(QSession.serializer(), session("s3", 31))))
        assertEquals("an older kept row does not win", listOf("renamed", "s1"), reads.sessionsPage(all).items.map { it.title })
        rows.dropSession("s1")
        assertEquals("a row deleted here is not joined again", null, rows.session("s1"))
        rows.keepSessions(listOf(ApiClient.json.decodeFromString(QSession.serializer(), session("s4", 31))))
        rows.dropGoneSessions(emptyList(), whole = true, known = setOf("s3"))
        assertEquals("a session made while the list was on its way stays", setOf("s4"), rows.sessionIds())
    }

    @Test
    fun aRecordingSentAfterTheListWasReadStandsThereWithoutANet() = runBlocking {
        answers["GET recordings"] = page(take("r1", 10))
        assertFalse(reads.recordingsPage(all).offline)
        answers["POST media/complete"] = take("r2", 11)
        transport.complete("k", QCompleteRequest("object", "clip", linkedRecordId = "s1", recording = QCompleteRecording(deviceCapturedAt = "2026-12-31T11:00:00Z")))
        netGoes()
        val shown = reads.recordingsPage(all)
        assertEquals(listOf("r2", "r1"), shown.items.map { it.id })
        assertTrue(shown.offline)
    }

    @Test
    fun aSessionChangedAfterItWasOpenedOpensWithoutANetAsItNowIs() = runBlocking {
        answers["GET sessions/s1"] = session("s1", 29)
        assertEquals("OPEN", reads.session("s1").state)
        answers["POST sessions/s1/finish"] = session("s1", 29, version = 2, state = "CLOSED")
        transport.finish("s1")
        answers["GET sessions/s2"] = session("s2", 30)
        reads.session("s2")
        answers["POST sessions/s2/respondents"] = """{"respondents":[{"id":"g1","name":"Asha"}]}"""
        transport.addRespondents("k", "s2", listOf(QRespondentInput(name = "Asha")))
        assertEquals("what was changed is read once more", linkedSetOf("s1", "s2"), changed)
        answers["GET sessions/s2"] = session("s2", 30, version = 2, title = "with Asha")
        reads.refresh(listOf("s2"))
        netGoes()
        assertEquals("CLOSED", reads.session("s1").state)
        assertEquals("CLOSED", reads.sessionRow("s1").state)
        assertEquals("with Asha", reads.session("s2").title)
    }
}

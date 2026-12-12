package com.fieldrepository.app.questionnaire.data

import com.fieldrepository.app.questionnaire.QFeature
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.yield
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant

class RecordByRaceTest {
    private val t0 = Instant.parse("2026-07-01T10:00:00Z")
    private var tick = 0L
    private val clock = { t0.plusSeconds(tick++) }

    private fun body(key: String) = QSessionCreate(
        clientKey = key, questionnaireId = "q_ctw3", workshopId = "w_bankura", sessionDate = "2026-07-01",
        startedAt = t0.toString(), participants = listOf(QArtisanRef("a1"))
    )

    private class GatedCreate(val inner: FakeSessionTransport) : SessionTransport by inner {
        val entered = CompletableDeferred<Unit>()
        val gate = CompletableDeferred<Unit>()
        override suspend fun createSession(idempotencyKey: String, body: QSessionCreate): QSession {
            entered.complete(Unit)
            gate.await()
            return inner.createSession(idempotencyKey, body)
        }
    }

    @QFeature("Q1")
    @Test
    fun `Record by changed while the create is in flight reaches the server`() = runBlocking {
        val outbox = SessionOutbox(InMemorySessionUnitStore(), clock = clock)
        outbox.startSession(body("c-fly"), "u3")
        val fake = FakeSessionTransport()
        val server = GatedCreate(fake)
        val pass = launch { outbox.sync(server, "u3") }
        server.entered.await()
        val edit = launch { outbox.setRecordBy("c-fly", "QUESTION", before = "SECTION") }
        yield()
        server.gate.complete(Unit)
        pass.join()
        edit.join()
        assertTrue(fake.bodies.first().contains("\"recordBy\":\"SECTION\""))
        outbox.sync(server, "u3")
        assertEquals("QUESTION", fake.serverRecordBy)
        assertTrue(outbox.unit("c-fly")!!.steps.all { it.state == StepState.DONE })
    }

    @QFeature("Q1")
    @Test
    fun `a guest added while the create is in flight is sent, not lost`() = runBlocking {
        val outbox = SessionOutbox(InMemorySessionUnitStore(), clock = clock)
        outbox.startSession(body("c-guest"), "u3")
        val fake = FakeSessionTransport()
        val server = GatedCreate(fake)
        val pass = launch { outbox.sync(server, "u3") }
        server.entered.await()
        val add = launch { outbox.addRespondent("c-guest", "local-g1", QRespondentInput(name = "Sita")) }
        yield()
        server.gate.complete(Unit)
        pass.join()
        add.join()
        outbox.sync(server, "u3")
        assertEquals(1, fake.calls.count { it == "respondent" })
        assertTrue(fake.bodies.any { it.contains("Sita") })
        assertTrue(outbox.unit("c-guest")!!.respondentIds.containsKey("local-g1"))
    }
}

package com.fieldrepository.app.questionnaire.data

import com.fieldrepository.app.questionnaire.QFeature
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.Instant

@QFeature("B4")
class QrJoinTest {
    private val payload = JoinQrPayload(
        clientKey = "c-2f6e9a", questionnaireId = "q_ctw3", workshopId = "w_bankura",
        sessionDate = "2026-07-01", participants = listOf("a1", "local-7")
    )

    @Test
    fun `the payload is the contract's shape`() {
        assertEquals(
            """{"v":1,"clientKey":"c-2f6e9a","questionnaireId":"q_ctw3","workshopId":"w_bankura","sessionDate":"2026-07-01","participants":["a1","local-7"]}""",
            JoinQr.encode(payload)
        )
        assertEquals(payload, JoinQr.decode(JoinQr.encode(payload)))
    }

    @Test
    fun `two phones with one clientKey resolve to one session`() = runBlocking {
        val server = FakeSessionTransport()
        val first = SessionOutbox(InMemorySessionUnitStore())
        val second = SessionOutbox(InMemorySessionUnitStore())
        val now = Instant.parse("2026-07-01T10:00:00Z")
        first.startSession(JoinQr.sessionCreate(payload, "u3", now), "u3")
        second.startSession(JoinQr.sessionCreate(JoinQr.decode(JoinQr.encode(payload))!!, "u4", now), "u4")

        first.sync(server, "u3")
        second.sync(server, "u4")

        assertEquals(1, server.sessionsByClientKey.size)
        assertEquals(2, server.calls.count { it == "session" })
    }
}

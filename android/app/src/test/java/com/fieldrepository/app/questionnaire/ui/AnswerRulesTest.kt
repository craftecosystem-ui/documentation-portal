package com.fieldrepository.app.questionnaire.ui

import com.fieldrepository.app.questionnaire.QFeature
import com.fieldrepository.app.questionnaire.data.InMemorySessionUnitStore
import com.fieldrepository.app.questionnaire.data.QAnswer
import com.fieldrepository.app.questionnaire.data.QAnswerResult
import com.fieldrepository.app.questionnaire.data.QAnswersPut
import com.fieldrepository.app.questionnaire.data.QArtisanRef
import com.fieldrepository.app.questionnaire.data.QErrorCodes
import com.fieldrepository.app.questionnaire.data.QFormDetail
import com.fieldrepository.app.questionnaire.data.QFormQuestion
import com.fieldrepository.app.questionnaire.data.QFormSection
import com.fieldrepository.app.questionnaire.data.QSessionCreate
import com.fieldrepository.app.questionnaire.data.QUserRef
import com.fieldrepository.app.questionnaire.data.QuestionnaireCopy
import com.fieldrepository.app.questionnaire.data.SessionOutbox
import com.fieldrepository.app.questionnaire.data.SessionTransport
import com.fieldrepository.app.questionnaire.data.FakeSessionTransport
import com.fieldrepository.app.questionnaire.data.QAnswersPutResponse
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant

class AnswerRulesTest {
    private val t0 = Instant.parse("2026-07-01T10:00:00Z")
    private val nandini = QAnswer(id = "ans1", version = 2, text = "Teak", artisanId = "a1", questionLineageId = "lin1", actor = QUserRef("u3", "Nandini Rao"))

    @QFeature("A11")
    @Test fun `a locked item the server refuses waits in the tray with P15, the others save`() = runBlocking {
        val outbox = SessionOutbox(InMemorySessionUnitStore(), clock = { t0 })
        outbox.startSession(QSessionCreate(clientKey = "c", questionnaireId = "q", sessionDate = "2026-07-01", startedAt = t0.toString(), participants = listOf(QArtisanRef("a1"), QArtisanRef("a2"))), "u9")
        outbox.addAnswers("c", QAnswersPut(AnswerModel.items("Sal", setOf("a1"), "lin1", "c", emptyList()) + AnswerModel.items("Bamboo", setOf("a2"), "lin1", "c", emptyList())))
        val fake = FakeSessionTransport()
        val server = object : SessionTransport by fake {
            override suspend fun putAnswers(body: QAnswersPut) = QAnswersPutResponse(body.items.map {
                if (it.artisanId == "a1") QAnswerResult(it.artisanId, it.questionLineageId, "FORBIDDEN", current = nandini, code = QErrorCodes.ANSWER_LOCKED)
                else QAnswerResult(it.artisanId, it.questionLineageId, "SAVED", answer = QAnswer(id = "x", version = 1, text = it.text))
            })
        }
        outbox.sync(server, "u9")
        val row = OutboxTrayModel.rows(outbox.unit("c")!!, { "Giriraj" }, { "D3" }).single()
        assertEquals("Answered by Nandini Rao. Only they or a lead can change it.", row.reason)
        assertNull("not a P9 choice: the answer is not this researcher's", row.conflict)
        assertFalse(row.sendAgain)
    }

    @QFeature("B39")
    @Test fun `Send without the conflicting answers lets the refused ones go and keeps what landed`() = runBlocking {
        val outbox = SessionOutbox(InMemorySessionUnitStore(), clock = { t0 })
        outbox.startSession(QSessionCreate(clientKey = "c2", questionnaireId = "q", sessionDate = "2026-07-01", startedAt = t0.toString(), participants = listOf(QArtisanRef("a1"), QArtisanRef("a2"))), "u9")
        outbox.addAnswers("c2", QAnswersPut(AnswerModel.items("Sal", setOf("a1"), "lin1", "c2", emptyList()) + AnswerModel.items("Bamboo", setOf("a2"), "lin1", "c2", emptyList())))
        val fake = FakeSessionTransport()
        val server = object : SessionTransport by fake {
            override suspend fun putAnswers(body: QAnswersPut) = QAnswersPutResponse(body.items.map {
                if (it.artisanId == "a1") QAnswerResult(it.artisanId, it.questionLineageId, "CONFLICT", current = QAnswer(id = "x", version = 3, text = "Teak"))
                else QAnswerResult(it.artisanId, it.questionLineageId, "SAVED", answer = QAnswer(id = "y", version = 1, text = it.text))
            })
        }
        outbox.sync(server, "u9")
        val rows = OutboxTrayModel.rows(outbox.unit("c2")!!, { "Giriraj" }, { "D3" })
        val step = OutboxTrayModel.conflictSteps(rows).single()
        outbox.dropConflicts("c2", step)
        assertTrue(outbox.unit("c2")!!.failedSteps.isEmpty())
        assertTrue("nothing is left to send again", outbox.unit("c2")!!.steps.none { it.kind == com.fieldrepository.app.questionnaire.data.StepKind.ANSWERS })
    }

    @QFeature("C8")
    @Test fun `a formatted answer keeps its plain words and its formatting, a plain one only its words`() {
        val rich = """{"blocks":[{"kind":"BULLET","spans":[{"text":"Teak"}]}]}"""
        val item = AnswerModel.items("Teak", setOf("a1"), "lin1", "s1", emptyList(), richText = rich).single()
        val wire = QAnswersPut(listOf(item)).wire().items.single()
        assertEquals("Teak", wire.text)
        assertEquals(rich, wire.richText)
        val plain = com.fieldrepository.app.questionnaire.portal.QuestionnairePortal.json.encodeToString(
            com.fieldrepository.app.questionnaire.data.QAnswersPutWire.serializer(),
            QAnswersPut(AnswerModel.items("Teak", setOf("a1"), "lin1", "s1", emptyList(), richText = " ")).wire()
        )
        assertFalse("no richText key for plain prose", plain.contains("richText"))
    }

    @QFeature("B24")
    @Test fun `Fill from profile asks the server per artisan, never over a typed answer, never for a guest`() {
        val typed = QAnswer(id = "t", text = "Teak", origin = "TYPED", artisanId = "a2", questionLineageId = "l-phone")
        val items = AnswerModel.prefillItems(listOf("a1", "a2", "R:g1"), "l-phone", "s1", listOf(typed))
        assertEquals(listOf("a1"), items.map { it.artisanId })
        assertEquals("PREFILL", items.single().origin)
        assertEquals("INDIVIDUAL", items.single().attribution)
        val again = AnswerModel.prefillItems(listOf("a1"), "l-phone", "s1", listOf(QAnswer(id = "p", text = "+91 98765 43210", origin = "PREFILL", artisanId = "a1", questionLineageId = "l-phone")))
        assertEquals("a prefill may refresh an earlier prefill", 1, again.size)
        assertEquals("phone", Instrument.from(QFormDetail("f", sections = listOf(QFormSection("s", code = "A", questions = listOf(QFormQuestion("q", artisanField = "phone")))))).sections.single().questions.single().artisanField)
    }
}

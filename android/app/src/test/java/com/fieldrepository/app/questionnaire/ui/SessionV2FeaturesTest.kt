package com.fieldrepository.app.questionnaire.ui

import com.fieldrepository.app.questionnaire.portal.QuestionnairePortal
import com.fieldrepository.app.questionnaire.QFeature
import com.fieldrepository.app.questionnaire.data.FakeSessionTransport
import com.fieldrepository.app.questionnaire.data.InMemorySessionUnitStore
import com.fieldrepository.app.questionnaire.data.ParticipantChange
import com.fieldrepository.app.questionnaire.data.QArtisanRef
import com.fieldrepository.app.questionnaire.data.QConsentBrief
import com.fieldrepository.app.questionnaire.data.QContinueRequest
import com.fieldrepository.app.questionnaire.data.QParticipant
import com.fieldrepository.app.questionnaire.data.QRecording
import com.fieldrepository.app.questionnaire.data.QSession
import com.fieldrepository.app.questionnaire.data.QSessionCreate
import com.fieldrepository.app.questionnaire.data.QSessionDetail
import com.fieldrepository.app.questionnaire.data.QSubject
import com.fieldrepository.app.questionnaire.data.QuestionnaireExport
import com.fieldrepository.app.questionnaire.data.SessionOutbox
import com.fieldrepository.app.questionnaire.data.StepKind
import com.fieldrepository.app.questionnaire.data.outboxJson
import com.fieldrepository.app.questionnaire.ui.ParticipantModel
import com.fieldrepository.app.questionnaire.ui.SessionEdit
import com.fieldrepository.app.questionnaire.ui.appendPage
import com.fieldrepository.app.questionnaire.ui.serverRow
import com.fieldrepository.app.questionnaire.ui.sessionsMenu
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant

class SessionV2FeaturesTest {
    private val t0 = Instant.parse("2026-07-01T10:00:00Z")

    @QFeature("B9")
    @Test fun `Edit session sends only what changed, on top of the version it read`() {
        val before = SessionEdit.of("2026-07-01", "FIRST_SITTING", "Bagru", "hi", null, "Under the neem")
        val patch = before.copy(place = "Bagru, Jaipur", note = "Under the neem").patch(version = 3, before = before)
        assertEquals(3, patch.version)
        assertEquals("Bagru, Jaipur", patch.place)
        assertNull(patch.note); assertNull(patch.sessionDate); assertNull(patch.purpose); assertNull(patch.languageCode)
        val body = QuestionnairePortal.json.parseToJsonElement(QuestionnairePortal.json.encodeToString(com.fieldrepository.app.questionnaire.data.QSessionPatch.serializer(), patch)).toString()
        assertFalse("never a title", body.contains("title"))
    }

    @Test fun `Edit session before it reaches the server rewrites the queued create`() = runBlocking {
        val outbox = SessionOutbox(InMemorySessionUnitStore(), clock = { t0 })
        outbox.startSession(QSessionCreate(clientKey = "c", questionnaireId = "q", sessionDate = "2026-07-01", startedAt = t0.toString(), participants = listOf(QArtisanRef("a1"), QArtisanRef("a2"))), "u1")
        val edit = SessionEdit.of("2026-07-02", "FOLLOW_UP", "Kolkata", "bn", null, "Second visit")
        assertTrue(outbox.editPendingSession("c", edit::applyTo))
        val frozen = outboxJson.decodeFromString(QSessionCreate.serializer(), outbox.unit("c")!!.steps.single { it.kind == StepKind.SESSION }.bodyJson!!)
        assertEquals("2026-07-02", frozen.sessionDate)
        assertEquals("FOLLOW_UP", frozen.purpose)
        assertEquals("Second visit", frozen.note)

        outbox.addParticipantChange("c", ParticipantChange("a2", ParticipantChange.JOIN, t0.toString()))
        assertTrue(outbox.removePendingParticipant("c", "a2"))
        val after = outbox.unit("c")!!
        assertEquals(listOf("a1"), outboxJson.decodeFromString(QSessionCreate.serializer(), after.steps.single { it.kind == StepKind.SESSION }.bodyJson!!).participants.map { it.artisanId })
        assertTrue(after.steps.none { it.kind == StepKind.PARTICIPANT })

        outbox.sync(FakeSessionTransport(), "u1")
        assertFalse(outbox.removePendingParticipant("c", "a1"))
        assertFalse(outbox.editPendingSession("c", edit::applyTo))
    }

    @Test fun `two sessions with the same person do not read alike in the list`() {
        val asha = listOf(QParticipant(artisanId = "a1", name = "Asha"))
        fun row(id: String, title: String) = serverRow(QSession(id = id, title = title, sessionDate = "2026-12-31", participants = asha))
        val bagru = row("s1", "Interview_2026-12-31_Bagru_Asha")
        val bhuj = row("s2", "Interview_2026-12-31_Bhuj_Asha")
        assertEquals(listOf("Interview_2026-12-31_Bagru_Asha", "Interview_2026-12-31_Bhuj_Asha"), listOf(bagru.heading, bhuj.heading))
        assertEquals("the person stands below", "Asha", bagru.beneath)
        assertEquals("without a title the person stands first, and only once", listOf("Asha", null), row("s3", "").let { listOf(it.heading, it.beneath) })
        assertNull(serverRow(QSession(id = "s4", title = "Interview_2026-12-31")).beneath)
    }

    @QFeature("B26")
    @Test fun `the CSV keeps the name the server gave it`() {
        assertEquals("FieldRepository_Artisan_Record.csv", QuestionnaireExport.dispositionFileName("""attachment; filename="FieldRepository_Artisan_Record.csv""""))
        assertEquals("Giriraj_Record.csv", QuestionnaireExport.dispositionFileName("attachment; filename=\"x.csv\"; filename*=UTF-8''Giriraj_Record.csv"))
        assertEquals("evil.csv", QuestionnaireExport.dispositionFileName("""attachment; filename="../../evil.csv""""))
        assertNull(QuestionnaireExport.dispositionFileName(null))
    }

    @Test fun `the CSV route is the server's`() {
        val method = com.fieldrepository.app.questionnaire.data.QuestionnaireApi::class.java.methods.single { it.name == "artisanRecordCsv" }
        assertEquals("artisans/{id}/record.csv", method.getAnnotation(retrofit2.http.GET::class.java)!!.value)
    }
}

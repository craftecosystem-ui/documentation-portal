package com.fieldrepository.app.recording

import com.fieldrepository.app.questionnaire.QFeature
import com.fieldrepository.app.questionnaire.data.QCompleteSubject
import com.fieldrepository.app.questionnaire.data.QTargetRef
import com.fieldrepository.app.questionnaire.data.QuestionnaireV2
import com.fieldrepository.app.questionnaire.data.SessionOutbox
import com.fieldrepository.app.questionnaire.ui.recorderLine
import com.fieldrepository.app.questionnaire.ui.replaceRemovesEarlier
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.security.MessageDigest

class RecordingRulesTest {
    @get:Rule val tmp = TemporaryFolder()

    private val draft = RecordingDraft(
        clientClipKey = "k1", sessionKey = "c1", questionnaireId = "f1", adtsPath = "/x.aac",
        deviceCapturedAt = "2026-07-01T10:00:00Z", targets = listOf(QTargetRef(questionLineageId = "lin7")),
        subjects = listOf(QCompleteSubject("a1"), QCompleteSubject("a2"), QCompleteSubject("R:g1")), label = "F7",
        m4aPath = "/x.m4a", sha256 = "abc", sizeBytes = 100, durationMs = 42_000
    )

    @QFeature("C1")
    @Test fun `a voice note on one question is a take with that question as its target`() {
        val clip = QuestionnaireV2.clipFrom(draft)
        assertEquals(listOf(QTargetRef(questionLineageId = "lin7")), clip.recording.targets)
        assertEquals("Q:lin7", clip.recording.targets.single().targetKey)
        assertEquals(3, clip.recording.rosterCount)
        assertTrue("never a file name: the server mints it", clip.label.startsWith("F7 ("))
    }

    @QFeature("B10")
    @Test fun `Answered by turns an unticked person PRESENT, never removed, and names the ones who answered`() {
        val subjects = SessionOutbox.withAnswered(draft.subjects, setOf("a1", "R:g1"))
        assertEquals(listOf("ANSWERED", "PRESENT", "ANSWERED"), subjects.map { it.role })
        assertTrue(subjects.filter { it.role == "ANSWERED" }.all { it.named })
        assertFalse("everyone ticked is not a subset", SessionOutbox.withAnswered(draft.subjects, setOf("a1", "a2", "R:g1")).any { it.named })
    }

    @QFeature("B14")
    @Test fun `a take is hashed on the phone exactly as the server hashes the object`() {
        val file = tmp.newFile("take.m4a").apply { writeBytes(ByteArray(200_000) { (it % 251).toByte() }) }
        val expected = MessageDigest.getInstance("SHA-256").digest(file.readBytes()).joinToString("") { "%02x".format(it) }
        assertEquals(expected, Remuxer.sha256(file))
        assertEquals("abc", QuestionnaireV2.clipFrom(draft).contentSha256)
    }

    @QFeature("B18")
    @Test fun `a replace removes the earlier take only for a content admin, for anyone else both stay`() {
        assertTrue(replaceRemovesEarlier(isContentAdmin = true))
        assertFalse(replaceRemovesEarlier(isContentAdmin = false))
        assertEquals("r0", QuestionnaireV2.clipFrom(draft.copy(replacesRecordingId = "r0")).recording.replacesRecordingId)
        assertEquals("r9", QuestionnaireV2.clipFrom(draft.copy(continuationOfId = "r9")).recording.continuationOfId)
    }

    @Test fun `during a call the bar says that the recording waits, not that it records`() {
        val running = RecordingService.State.Recording(draft.copy(label = "Whole session"), 0, 0, null)
        assertEquals("Recording Whole session", recorderLine(running))
        val held = running.copy(pausedAt = 5_000, waitsForCall = true)
        assertEquals(RecordingService.WAITS_FOR_CALL, recorderLine(held))
        assertEquals(5_000, held.elapsedMs(now = 90_000))
        assertEquals("a pause of one's own is no call", "Recording Whole session", recorderLine(running.copy(pausedAt = 5_000)))
    }
}

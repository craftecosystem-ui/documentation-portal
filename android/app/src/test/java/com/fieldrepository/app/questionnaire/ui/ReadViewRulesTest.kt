package com.fieldrepository.app.questionnaire.ui

import com.fieldrepository.app.questionnaire.QFeature
import com.fieldrepository.app.questionnaire.data.QAnswer
import com.fieldrepository.app.questionnaire.data.QConsentVerdict
import com.fieldrepository.app.questionnaire.data.QParticipant
import com.fieldrepository.app.questionnaire.data.QRecording
import com.fieldrepository.app.questionnaire.data.QRecordingEvent
import com.fieldrepository.app.questionnaire.data.QRespondent
import com.fieldrepository.app.questionnaire.data.QRevision
import com.fieldrepository.app.questionnaire.data.QSessionDetail
import com.fieldrepository.app.questionnaire.data.QSubject
import com.fieldrepository.app.questionnaire.data.QTranscript
import com.fieldrepository.app.questionnaire.data.QUserRef
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Test

class ReadViewRulesTest {
    private val detail = QSessionDetail(
        id = "s1", sessionDate = "2026-07-01",
        participants = listOf(QParticipant("a1", "Giriraj")),
        recordings = listOf(
            QRecording("r1", subjects = listOf(QSubject("a1", position = 2)), estimated = false),
            QRecording("r2", subjects = listOf(QSubject("a1")), filing = "NEEDS_DECISION")
        )
    )

    @QFeature("B27")
    @Test fun `Approve is held back with its reason until the session can be approved`() {
        assertEquals("Decide on 1 take first.", approveBlocker(detail))
        assertEquals("Add who was there first.", approveBlocker(detail.copy(participants = emptyList())))
        assertNull("a guest is somebody who was there", approveBlocker(detail.copy(participants = emptyList(), respondents = listOf(QRespondent("g1", name = "Ravi")), recordings = detail.recordings.take(1))))
        assertEquals("Nothing recorded or answered yet.", approveBlocker(detail.copy(recordings = emptyList())))
        assertNull(approveBlocker(detail.copy(recordings = emptyList(), answers = listOf(QAnswer(text = "Teak", artisanId = "a1", questionLineageId = "l1")))))
        assertEquals("1 repeat · 1 needs a decision", reviewFlags(detail))
    }
}

package com.fieldrepository.app.questionnaire.data

import android.media.AudioManager
import com.fieldrepository.app.recording.RecordingDraft
import com.fieldrepository.app.recording.RecordingService
import com.fieldrepository.app.recording.RecoveryScanner
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import com.fieldrepository.app.questionnaire.QFeature

@QFeature("B38")
class SyncPassResilienceTest {
    @Test fun `a legacy entry the server keeps answering without taking no longer holds the v2 queue`() = runBlocking {
        var ran = false
        val outcome = QuestionnaireSync.pass(
            legacyDrain = { },
            legacyQuestionnaireWaiting = { 1 },
            v2 = { ran = true; SessionOutbox.PassResult(1, 0, 0) },
            serverAnswering = { true }
        )
        assertTrue(ran)
        assertTrue(outcome.v2Ran)
    }

    @Test fun `P13 Discard never deletes a take that has been queued since the prompt opened`() {
        val draft = RecordingDraft(clientClipKey = "k1", sessionKey = "c", questionnaireId = "q", adtsPath = "/x.aac", deviceCapturedAt = "2026-07-01T10:00:00Z", label = "D3")
        assertTrue(RecoveryScanner.safeToDiscard(draft, emptySet()))
        assertFalse("queued since", RecoveryScanner.safeToDiscard(draft.copy(queued = true), emptySet()))
        assertFalse("already in the outbox", RecoveryScanner.safeToDiscard(draft, setOf("k1")))
        assertFalse("gone from disk", RecoveryScanner.safeToDiscard(null, emptySet()))
    }
}

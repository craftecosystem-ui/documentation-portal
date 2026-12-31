package com.fieldrepository.app.recording

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RecordingBarTest {
    private val draft = RecordingDraft(
        clientClipKey = "k1", sessionKey = "c1", questionnaireId = "f1", adtsPath = "/x.aac",
        deviceCapturedAt = "2026-12-31T10:00:00Z", label = "Whole session", sessionTitle = "Asha, Bina"
    )
    private val running = RecordingService.State.Recording(draft, 0, 0, null)

    @Test fun `a recording that runs or waits is shown wherever its own recorder is not`() {
        assertTrue(recordingBarNeeded(running, recordersOnScreen = 0))
        assertTrue(recordingBarNeeded(running.copy(pausedAt = 5, waitsForCall = true), recordersOnScreen = 0))
        assertFalse(recordingBarNeeded(running, recordersOnScreen = 1))
        assertFalse(recordingBarNeeded(RecordingService.State.Finished(draft, "stop"), recordersOnScreen = 0))
        assertFalse(recordingBarNeeded(RecordingService.State.Idle, recordersOnScreen = 0))
    }

    @Test fun `the right to notify is asked for once, and never where nothing has to be asked`() {
        assertTrue(RecordingNotice.mayAsk(sdk = 33, shows = false, asked = false))
        assertFalse(RecordingNotice.mayAsk(sdk = 33, shows = false, asked = true))
        assertFalse(RecordingNotice.mayAsk(sdk = 33, shows = true, asked = false))
        assertFalse(RecordingNotice.mayAsk(sdk = 32, shows = false, asked = false))
    }

    @Test fun `the leaving sentence promises a notification only where there is one`() {
        assertTrue(RecordingNotice.leavingSentence(shows = true).endsWith("and so does the notification."))
        assertEquals(
            "What you have recorded is kept either way. If it goes on, a bar on every page of the app shows it and stops it. " + RecordingNotice.UNSEEN_OUTSIDE,
            RecordingNotice.leavingSentence(shows = false)
        )
    }

    @Test fun `closing the app ends a recording that nothing else would show`() {
        assertTrue(RecordingNotice.endsWithTheApp(running, shows = false))
        assertTrue("also one that waits", RecordingNotice.endsWithTheApp(running.copy(pausedAt = 5, waitsForCall = true), shows = false))
        assertFalse(RecordingNotice.endsWithTheApp(running, shows = true))
        assertFalse(RecordingNotice.endsWithTheApp(RecordingService.State.Idle, shows = false))
    }
}

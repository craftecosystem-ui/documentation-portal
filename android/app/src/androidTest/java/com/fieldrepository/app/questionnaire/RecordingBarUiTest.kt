package com.fieldrepository.app.questionnaire

import android.Manifest
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.rule.GrantPermissionRule
import com.fieldrepository.app.recording.RecordingBar
import com.fieldrepository.app.recording.RecordingDraft
import com.fieldrepository.app.recording.RecordingDrafts
import com.fieldrepository.app.recording.RecordingNotice
import com.fieldrepository.app.recording.RecordingService
import org.junit.After
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeFalse
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.time.Instant
import java.util.UUID

@RunWith(AndroidJUnit4::class)
class RecordingBarUiTest {
    @get:Rule(order = 0)
    val microphone: GrantPermissionRule = GrantPermissionRule.grant(Manifest.permission.RECORD_AUDIO)

    @get:Rule(order = 1)
    val compose = createComposeRule()

    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val key = "bar-test-" + UUID.randomUUID()
    private val draft = RecordingDraft(
        clientClipKey = key, sessionKey = "bar-test-session", questionnaireId = "bar-test",
        adtsPath = File(RecordingDrafts.dir(context.filesDir), "$key.aac").absolutePath,
        deviceCapturedAt = Instant.now().toString(), label = "Whole session", sessionTitle = "Asha, Bina"
    )

    @After
    fun tidy() {
        RecordingService.stop(context, "leave")
        waitFor { RecordingService.state.value !is RecordingService.State.Recording }
        RecordingDrafts.delete(context.filesDir, RecordingDrafts.read(context.filesDir, key) ?: draft, keepAudio = false)
        RecordingService.clearFinished()
    }

    private fun waitFor(condition: () -> Boolean): Boolean {
        val end = System.currentTimeMillis() + 15_000
        while (System.currentTimeMillis() < end) {
            if (condition()) return true
            Thread.sleep(100)
        }
        return condition()
    }

    @Test
    fun withoutTheRightToNotifyTheBarShowsTheRecordingAndStopsIt() {
        assumeFalse("this phone already shows notifications", RecordingNotice.shows(context))
        compose.setContent { RecordingBar() }
        compose.onNodeWithTag("recording.bar").assertDoesNotExist()
        RecordingDrafts.write(context.filesDir, draft)
        RecordingService.start(context, draft)
        assertTrue("it records without the right", waitFor { RecordingService.state.value is RecordingService.State.Recording })
        compose.waitUntil(5_000) { compose.onAllNodesWithTagCount("recording.bar") == 1 }
        compose.onNodeWithText("Recording Whole session").assertIsDisplayed()
        compose.onNodeWithText("Asha, Bina").assertIsDisplayed()
        compose.onNodeWithTag("recording.bar.stop").performClick()
        assertTrue("the bar stops it", waitFor { RecordingService.state.value is RecordingService.State.Finished })
        assertTrue("and it is kept", RecordingDrafts.read(context.filesDir, key)?.finished == true)
    }

    private fun androidx.compose.ui.test.junit4.ComposeContentTestRule.onAllNodesWithTagCount(tag: String): Int =
        onAllNodes(androidx.compose.ui.test.hasTestTag(tag)).fetchSemanticsNodes().size
}

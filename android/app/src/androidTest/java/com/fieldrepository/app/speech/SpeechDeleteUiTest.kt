package com.fieldrepository.app.speech

import android.os.SystemClock
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.fieldrepository.app.data.TokenStore
import com.fieldrepository.app.data.UserDto
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

@RunWith(AndroidJUnit4::class)
class SpeechDeleteUiTest {
    @get:Rule
    val compose = createComposeRule()

    private val context = InstrumentationRegistry.getInstrumentation().targetContext

    private val account = "two-taps"

    private val before = TokenStore(context).getUser()

    private var recordings = emptyList<File>()

    private fun left() = recordings.map { it.exists() }

    private fun spoken(seconds: Int): File = runBlocking {
        val tape = SpeechKept.begin(context, account, "hi-IN").apply { write(FloatArray(seconds * SPEECH_SAMPLE_RATE)) }
        checkNotNull(SpeechKept.finish(context, account, tape))
    }

    private fun tapTheFirstDelete() {
        compose.onAllNodes(hasContentDescription("Delete ", substring = true)).onFirst().performClick()
        compose.mainClock.advanceTimeBy(100)
        SystemClock.sleep(400)
        compose.mainClock.advanceTimeBy(100)
    }

    @After
    fun leaveNothing() {
        recordings.forEach { val _ = it.delete() }
        TokenStore(context).setUser(before)
    }

    @Test
    fun aKeptRecordingGoesOnlyAfterTheQuestionAndOnlyTheOneItNames() {
        TokenStore(context).setUser(UserDto(id = account, email = "$account@example.org", name = account, role = "DESIGNER"))
        recordings = listOf(spoken(3), spoken(5))
        compose.setContent { Column(Modifier.verticalScroll(rememberScrollState())) { SpeechPackList() } }
        compose.waitForIdle()
        compose.mainClock.autoAdvance = false

        tapTheFirstDelete()
        tapTheFirstDelete()
        assertEquals("Two quick taps deleted without an answer.", listOf(true, true), left())

        compose.onNodeWithText("3 seconds long", substring = true).assertExists()
        compose.onNodeWithText("Keep it").performClick()
        compose.mainClock.advanceTimeBy(500)
        assertEquals("Keeping deleted.", listOf(true, true), left())

        tapTheFirstDelete()
        compose.onNodeWithText("Delete it").assertIsNotEnabled().performClick()
        SystemClock.sleep(400)
        assertEquals("A tap meant for the list answered the question.", listOf(true, true), left())

        compose.mainClock.advanceTimeBy(1_000)
        compose.onNodeWithText("Delete it").assertIsEnabled().performClick()
        val until = SystemClock.uptimeMillis() + 5_000
        while (recordings.first().exists() && SystemClock.uptimeMillis() < until) SystemClock.sleep(50)
        SystemClock.sleep(400)
        assertEquals("Not exactly the recording that was named is gone.", listOf(false, true), left())
        compose.mainClock.autoAdvance = true
        compose.waitForIdle()
        compose.onAllNodesWithText("Delete it").assertCountEquals(0)
    }
}

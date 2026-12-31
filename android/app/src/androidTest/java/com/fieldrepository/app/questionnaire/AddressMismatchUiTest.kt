package com.fieldrepository.app.questionnaire

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasAnyDescendant
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.fieldrepository.app.questionnaire.ui.AddressMismatchNotice
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class AddressMismatchUiTest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    fun theSentenceAndItsTwoButtonsComeAndGoInAPlaceTheScreenReaderWatches() {
        var sentence by mutableStateOf<String?>(null)
        val pressed = mutableListOf<String>()
        compose.setContent { AddressMismatchNotice(sentence, onTake = { pressed += "take" }, onKeep = { pressed += "keep"; sentence = null }) }
        val watched = SemanticsMatcher.expectValue(SemanticsProperties.LiveRegion, LiveRegionMode.Polite)
        compose.onNode(watched).assertExists()
        compose.onNodeWithTag("q-address-differs").assertDoesNotExist()

        compose.runOnIdle { sentence = "The address here is Jaipur, but the workshop is in Kachchh." }
        compose.onNodeWithText("The address here is Jaipur, but the workshop is in Kachchh.").assertIsDisplayed()
        compose.onNode(watched and hasAnyDescendant(hasTestTag("q-address-differs"))).assertExists()
        compose.runOnIdle { assertEquals(emptyList<String>(), pressed) }

        compose.onNodeWithText("Take the workshop's address").assertIsDisplayed().performClick()
        compose.onNodeWithText("Keep mine").assertIsDisplayed().performClick()
        compose.runOnIdle { assertEquals(listOf("take", "keep"), pressed) }
        compose.onNodeWithTag("q-address-differs").assertDoesNotExist()
    }
}

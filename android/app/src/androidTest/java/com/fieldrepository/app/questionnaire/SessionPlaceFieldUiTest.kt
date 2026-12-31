package com.fieldrepository.app.questionnaire

import android.graphics.Bitmap
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredWidth
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.UiDevice
import com.fieldrepository.app.questionnaire.data.QSessionLocation
import com.fieldrepository.app.questionnaire.ui.EditSessionDialog
import com.fieldrepository.app.questionnaire.ui.LocalSessionLocationCard
import com.fieldrepository.app.questionnaire.ui.SessionEdit
import com.fieldrepository.app.questionnaire.ui.SessionPlaceField
import com.fieldrepository.app.questionnaire.ui.SessionWhere
import com.fieldrepository.app.ui.StatedPlace
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

@RunWith(AndroidJUnit4::class)
class SessionPlaceFieldUiTest {
    @get:Rule
    val compose = createComposeRule()

    private val pin = QSessionLocation(26.8105, 75.5466, placeName = "Bagru, Jaipur, Rajasthan")

    private fun capture(name: String) {
        val bitmap = compose.onNodeWithTag("place.frame").captureToImage().asAndroidBitmap()
        val root = File(InstrumentationRegistry.getInstrumentation().targetContext.getExternalFilesDir(null), "design-fidelity/AndroidSessionPlace")
        root.mkdirs()
        File(root, "impl-android-$name.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    private fun field(start: SessionWhere, widthDp: Int, fontScale: Float = 1f, onValue: (SessionWhere) -> Unit) {
        var value by mutableStateOf(start)
        compose.setContent {
            MaterialTheme {
                CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, fontScale)) {
                    Box(Modifier.requiredWidth(widthDp.dp).background(MaterialTheme.colorScheme.background).padding(16.dp).testTag("place.frame")) {
                        SessionPlaceField(value = value, onChange = { update -> value = update(value); onValue(value) })
                    }
                }
            }
        }
        compose.waitForIdle()
    }

    @Test fun theNewSessionPlaceSearchesTypesAndUnpins() {
        val seen = mutableListOf<SessionWhere>()
        field(SessionWhere("Bagru, Jaipur", pin), 390) { seen += it }
        compose.onNodeWithText("Search a place").assertExists()
        compose.onNodeWithText("Pick on map").assertExists()
        compose.onNodeWithText("Pinned at 26.81050, 75.54660").assertExists()
        capture("phone")
        compose.onNodeWithTag("q-place-unpin").performClick()
        compose.waitForIdle()
        assertNull(seen.last().location)
        assertEquals("Bagru, Jaipur", seen.last().place)
        compose.onNodeWithTag("q-place-text").performTextReplacement("Sanganer")
        compose.waitForIdle()
        assertEquals("Sanganer", seen.last().place)
    }

    @Test fun thePlaceFieldAtTabletWidth() {
        field(SessionWhere("Bagru, Jaipur", pin), 840) {}
        compose.onNodeWithText("Pick on map").assertExists()
        capture("tablet")
    }

    @Test fun theEditDialogPrefillsThePinAndSavesItsRemoval() {
        var saved: SessionEdit? = null
        val initial = SessionEdit.of("2026-11-09", "FIRST_SITTING", "Bagru, Jaipur", "hi", null, "Neem tree", pin)
        compose.setContent { MaterialTheme { EditSessionDialog(initial, onDismiss = {}) { saved = it } } }
        compose.waitForIdle()
        compose.onNodeWithText("Pinned at 26.81050, 75.54660").assertExists()
        compose.onNodeWithTag("q-place-unpin").performClick()
        compose.onNodeWithText("Save").performClick()
        compose.waitForIdle()
        assertNotNull(saved)
        val patch = saved!!.patch(4, initial)
        assertEquals(true, patch.clearLocation)
        assertNull(patch.location)
    }

    @Test fun anAddressTypedWithoutCoordinatesIsThereWhenTheEditIsOpenedAgain() {
        var row by mutableStateOf(SessionEdit.of("2026-12-31", "FIRST_SITTING", "Bhuj", "hi", null, null))
        var round by mutableIntStateOf(0)
        val typed = StatedPlace(state = "Gujarat", district = "Kachchh", village = "Nirona")
        compose.setContent {
            MaterialTheme {
                CompositionLocalProvider(LocalSessionLocationCard provides { _, _, kept, _, _ -> TextButton(onClick = { kept.value = typed }) { Text("Type the address") } }) {
                    key(round) { EditSessionDialog(row, onDismiss = {}) { row = it; round += 1 } }
                }
            }
        }
        compose.onNodeWithTag("q-place-text").assertTextContains("Bhuj")
        repeat(2) { times ->
            compose.onNodeWithText("Type the address").performClick()
            compose.onNodeWithText("Save").performClick()
            compose.waitForIdle()
            assertEquals(times + 1, round)
            assertEquals("Bhuj, Nirona, Kachchh, Gujarat", row.place)
            compose.onNodeWithTag("q-place-text").assertTextContains("Bhuj, Nirona, Kachchh, Gujarat")
        }
        val long = "B".repeat(190)
        compose.onNodeWithTag("q-place-text").performTextReplacement(long)
        compose.onNodeWithText("Type the address").performClick()
        compose.onNodeWithTag("q-place-text").performScrollTo()
        compose.onNodeWithText("Save").performClick()
        compose.waitForIdle()
        assertEquals("A place that is too long was saved.", 2, round)
        compose.onNodeWithText("The place is too long with this address. Shorten the place.").assertIsDisplayed()
        compose.onNodeWithTag("q-place-text").assertIsDisplayed().assertTextContains(long)
    }

    @Test fun aTouchBesideTheEditOrBackNeverLosesWhatWasTyped() {
        val device = UiDevice.getInstance(InstrumentationRegistry.getInstrumentation())
        val typed = StatedPlace(state = "Gujarat", district = "Kachchh", village = "Nirona")
        var closed by mutableIntStateOf(0)
        compose.setContent {
            MaterialTheme {
                CompositionLocalProvider(LocalSessionLocationCard provides { _, _, kept, _, _ -> TextButton(onClick = { kept.value = typed }) { Text("Type the address") } }) {
                    key(closed) { EditSessionDialog(SessionEdit.of("2026-12-31", "FIRST_SITTING", "Bhuj", "hi", null, null), onDismiss = { closed += 1 }) {} }
                }
            }
        }
        fun settle() {
            device.waitForIdle()
            compose.waitForIdle()
        }
        fun asked(what: String) {
            settle()
            assertEquals("$what closed the window.", 0, closed)
            compose.onNodeWithText("Unsaved changes").assertExists("$what did not ask.")
            compose.onNodeWithText("Keep editing").performClick()
            settle()
            compose.onNodeWithText("Unsaved changes").assertDoesNotExist()
        }
        compose.onNodeWithText("Type the address").performClick()
        settle()
        device.click(4, device.displayHeight / 2)
        settle()
        assertEquals("A touch beside the window closed it.", 0, closed)
        compose.onNodeWithText("Unsaved changes").assertDoesNotExist()
        device.pressBack()
        asked("Back")
        compose.onNodeWithText("Cancel").performClick()
        asked("Cancel")
        device.pressBack()
        settle()
        compose.onNodeWithText("Discard").performClick()
        settle()
        assertEquals("Discard did not close the window.", 1, closed)
        device.pressBack()
        settle()
        assertEquals("Back did not close an unchanged window.", 2, closed)
        compose.onNodeWithText("Cancel").performClick()
        settle()
        assertEquals("Cancel did not close an unchanged window.", 3, closed)
    }
}

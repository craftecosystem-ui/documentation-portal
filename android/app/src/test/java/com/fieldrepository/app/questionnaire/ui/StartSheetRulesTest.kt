package com.fieldrepository.app.questionnaire.ui

import com.fieldrepository.app.questionnaire.QFeature
import com.fieldrepository.app.questionnaire.data.QArtisanOption
import com.fieldrepository.app.questionnaire.data.QConfig
import com.fieldrepository.app.questionnaire.data.QFormOption
import com.fieldrepository.app.questionnaire.data.QSubjects
import com.fieldrepository.app.questionnaire.data.QWorkshopOption
import com.fieldrepository.app.ui.StatedPlace
import com.fieldrepository.app.questionnaire.data.QSessionLocation
import com.fieldrepository.app.questionnaire.data.QuestionnaireCopy
import com.fieldrepository.app.questionnaire.data.RespondentKind
import com.fieldrepository.app.questionnaire.portal.QuestionnairePortal
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant
import java.time.LocalDate

class StartSheetRulesTest {
    @QFeature("B36")
    @Test fun `with no answer from the server v2 reads as off, and its switches have safe defaults`() {
        val config = QuestionnairePortal.json.decodeFromString(QConfig.serializer(), "{}")
        assertFalse(config.v2Enabled)
        assertTrue("transcription ships paused", config.transcriptionPaused)
        assertEquals(80, config.noteMaxChars)
        assertTrue(QuestionnairePortal.json.decodeFromString(QConfig.serializer(), """{"v2Enabled":true,"portal":"designer-portal"}""").v2Enabled)
    }

    @Test fun `the session files under the design workshop on this portal`() {
        val create = StartForm(workshopId = "dw1", questionnaireId = "f1", artisanIds = listOf("a1")).toCreate("c3", null, Instant.EPOCH)
        if (QuestionnairePortal.FILES_UNDER_DESIGN_WORKSHOP) {
            assertEquals("dw1", create.designWorkshopId); assertNull(create.workshopId)
        } else {
            assertEquals("dw1", create.workshopId); assertNull(create.designWorkshopId)
        }
        assertEquals(QuestionnaireCopy.s("guest.someoneElse"), "Someone else")
    }

    @Test fun `the place of a workshop goes with it, a typed one stays`() {
        val bhuj = QWorkshopOption(id = "w1", title = "Bhuj", place = "Bhuj")
        val patan = QWorkshopOption(id = "w2", title = "Patan", place = "Patan")
        val nowhere = QWorkshopOption(id = "w3", title = "No place yet")
        val atBhuj = StartForm().withWorkshop(bhuj)
        assertEquals("Bhuj", atBhuj.place)
        assertEquals("Patan", atBhuj.withWorkshop(patan).place)
        assertEquals("", atBhuj.withWorkshop(nowhere).place)
        assertEquals("", atBhuj.withWorkshop(null).place)
        assertEquals("", atBhuj.withWorkshop(null).workshopId)
        assertEquals("Ajrakhpur", atBhuj.copy(place = "Ajrakhpur").withWorkshop(patan).place)
    }

    @Test fun `state and district of a workshop go with it, chosen ones stay`() {
        val bhuj = QWorkshopOption(id = "w1", title = "Bhuj", place = "Bhuj", district = "Kachchh", state = "Gujarat")
        val barmer = QWorkshopOption(id = "w2", title = "Barmer", place = "Barmer", district = "Barmer", state = "Rajasthan")
        val nowhere = QWorkshopOption(id = "w3", title = "No place yet")
        val kachchh = StatedPlace(state = "Gujarat", district = "Kachchh")
        val atBhuj = StartForm().withWorkshop(bhuj)
        assertEquals(kachchh, atBhuj.statedPlace)
        assertEquals(StatedPlace(state = "Rajasthan", district = "Barmer"), atBhuj.withWorkshop(barmer).statedPlace)
        assertEquals(StatedPlace(), atBhuj.withWorkshop(nowhere).statedPlace)
        assertEquals(StatedPlace(), atBhuj.withWorkshop(null).statedPlace)
        val chosen = StatedPlace(state = "Gujarat", district = "Patan")
        assertEquals("another district keeps its state", chosen, atBhuj.copy(statedPlace = chosen).withWorkshop(barmer).statedPlace)
        val pinned = atBhuj.copy(location = QSessionLocation(latitude = 23.2, longitude = 69.6, state = "Gujarat", district = "Kachchh"))
        val moved = pinned.withWorkshop(barmer)
        assertEquals("Rajasthan", moved.location?.state)
        assertEquals("Barmer", moved.location?.district)
        assertEquals(23.2, moved.location?.latitude ?: 0.0, 0.0)
        assertNull(pinned.withWorkshop(null).location?.state)
        val device = StatedPlace(state = "West Bengal", district = "Paschim Medinipur", village = "Kharagpur", pincode = "721302")
        assertEquals(kachchh, StartForm(statedPlace = device).withWorkshop(bhuj, device).statedPlace)
        assertEquals("a chosen address is no device address", device, StartForm(statedPlace = device).withWorkshop(bhuj).statedPlace)
    }

    @Test
    fun anAddressChosenByHandIsSavedWithThePlaceWhenThereAreNoCoordinates() {
        val alpha = QWorkshopOption(id = "w1", title = "Alpha Visit", place = "Alphapur", district = "Kachchh", state = "Gujarat")
        val beta = QWorkshopOption(id = "w2", title = "Beta Visit", place = "Betapur", district = "Dharwad", state = "Karnataka")
        fun placeOf(form: StartForm, workshop: QWorkshopOption? = null) =
            form.copy(questionnaireId = "f1", artisanIds = listOf("a1")).toCreate("k", null, Instant.EPOCH, workshop).place
        val byHand = StatedPlace(state = "Gujarat", district = "Kachchh", village = "Nirona")
        assertEquals("Nirona, Kachchh, Gujarat", placeOf(StartForm(statedPlace = byHand)))
        assertEquals("nirona, Kachchh, Gujarat, 370465", placeOf(StartForm(place = "nirona", statedPlace = byHand.copy(pincode = "370465"))))
        assertEquals("Nirona", placeOf(StartForm(place = "Nirona", statedPlace = byHand, location = QSessionLocation(latitude = 23.4, longitude = 69.5, state = "Gujarat"))))
        assertEquals("Alphapur", placeOf(StartForm().withWorkshop(alpha), alpha))
        assertEquals("Alphapur", placeOf(StartForm().withWorkshop(alpha)))
        assertEquals("Betapur, Kachchh, Gujarat", placeOf(StartForm(statedPlace = byHand.copy(village = "")).withWorkshop(beta), beta))
        assertEquals("Alphapur", placeOf(StartForm(statedPlace = byHand.copy(village = "")).withWorkshop(alpha), alpha))
    }

    @Test
    fun aStartThatCannotBePressedSaysWhatIsMissing() {
        assertEquals("start.missingForm", StartForm().missing)
        assertEquals("start.missingArtisan", StartForm(questionnaireId = "f1").missing)
        assertNull(StartForm(questionnaireId = "f1", artisanIds = listOf("a1")).missing)
    }
}

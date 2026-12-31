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
        assertEquals("Kachchh, Gujarat", placeOf(StartForm(statedPlace = byHand.copy(village = "")).withWorkshop(beta), beta))
        assertEquals("Alphapur", placeOf(StartForm(statedPlace = byHand.copy(village = "")).withWorkshop(alpha), alpha))
    }

    @Test
    fun aStartThatCannotBePressedSaysWhatIsMissing() {
        assertEquals("start.missingForm", StartForm().missing)
        assertEquals("start.missingArtisan", StartForm(questionnaireId = "f1").missing)
        assertNull(StartForm(questionnaireId = "f1", artisanIds = listOf("a1")).missing)
    }

    @Test
    fun anAddressThatDoesNotFitTheWorkshopIsNamedAndNothingChangesWithoutAPress() {
        val alpha = QWorkshopOption(id = "w1", title = "Alpha Visit", place = "Alphapur", district = "Kachchh", state = "Gujarat")
        val byHand = StartForm(questionnaireId = "f1", artisanIds = listOf("a1"), statedPlace = StatedPlace(state = "Rajasthan", district = "Jaipur", village = "Bagru", pincode = "303007"))
        val chosen = byHand.withWorkshop(alpha)
        assertEquals(byHand.statedPlace, chosen.statedPlace)
        assertEquals(
            "The address here is Jaipur, Rajasthan, but the workshop Alpha Visit is in Kachchh, Gujarat.",
            chosen.addressMismatch(alpha)?.sentence(alpha.title)
        )
        assertTrue("starting is never blocked", chosen.canStart)
        assertEquals("Patan, Gujarat", chosen.copy(statedPlace = StatedPlace(state = "Gujarat", district = "Patan")).addressMismatch(alpha)?.let { "${it.district}, ${it.state}" })
        val pinned = chosen.copy(location = QSessionLocation(latitude = 26.8, longitude = 75.5, state = "Rajasthan", district = "Jaipur"))
        assertEquals("Rajasthan", pinned.addressMismatch(alpha)?.state)
    }

    @Test
    fun anAddressThatFitsOrIsMissingBringsNoWord() {
        val alpha = QWorkshopOption(id = "w1", title = "Alpha Visit", district = "Kachchh", state = "Gujarat")
        val nowhere = QWorkshopOption(id = "w3", title = "No place yet")
        val jaipur = StartForm(statedPlace = StatedPlace(state = "Rajasthan", district = "Jaipur"))
        assertNull(StartForm().withWorkshop(alpha).addressMismatch(alpha))
        assertNull(StartForm().addressMismatch(alpha))
        assertNull(StartForm(statedPlace = StatedPlace(state = "gujarat ", village = "Nirona")).addressMismatch(alpha))
        assertNull(jaipur.addressMismatch(null))
        assertNull(jaipur.addressMismatch(nowhere))
    }

    @Test
    fun theTwoAnswersToAnAddressThatDoesNotFit() {
        val alpha = QWorkshopOption(id = "w1", title = "Alpha Visit", place = "Alphapur", district = "Kachchh", state = "Gujarat")
        val beta = QWorkshopOption(id = "w2", title = "Beta Visit", place = "Betapur", district = "Dharwad", state = "Karnataka")
        val jaipur = StatedPlace(state = "Rajasthan", district = "Jaipur", village = "Bagru", pincode = "303007")
        val chosen = StartForm(statedPlace = jaipur, note = "a note").withWorkshop(alpha)
        val taken = chosen.withWorkshopAddress(alpha)
        assertEquals(StatedPlace(state = "Gujarat", district = "Kachchh"), taken.statedPlace)
        assertNull(taken.addressMismatch(alpha))
        assertEquals("a note", taken.note)
        assertEquals("Alphapur", taken.placeToSave(alpha))
        assertEquals("the next workshop brings its own", "Dharwad", taken.withWorkshop(beta).statedPlace.district)
        val located = chosen.copy(location = QSessionLocation(latitude = 26.8, longitude = 75.5, state = "Rajasthan", district = "Jaipur", village = "Bagru", subjectLatitude = 26.9, subjectLongitude = 75.6))
            .withWorkshopAddress(alpha).location
        assertEquals(QSessionLocation(latitude = 26.8, longitude = 75.5, state = "Gujarat", district = "Kachchh"), located)

        val kept = chosen.copy(addressKept = chosen.addressMismatch(alpha))
        assertEquals(jaipur, kept.statedPlace)
        assertNull(kept.addressMismatch(alpha))
        val reopened = QuestionnairePortal.json.decodeFromString(StartForm.serializer(), QuestionnairePortal.json.encodeToString(StartForm.serializer(), kept))
        assertNull("a kept draft does not ask again", reopened.addressMismatch(alpha))
        assertEquals("another workshop is another question", "Karnataka", kept.withWorkshop(beta).addressMismatch(beta)?.theirState)
        assertEquals("so is another state", "Kerala", kept.copy(statedPlace = StatedPlace(state = "Kerala")).addressMismatch(alpha)?.state)
    }

    private val alphaVisit = QWorkshopOption(id = "w1", title = "Alpha Visit", place = "Alphapur", district = "Kachchh", state = "Gujarat")
    private val betaVisit = QWorkshopOption(id = "w2", title = "Beta Visit", place = "Betapur", district = "Dharwad", state = "Karnataka")
    private val jaipur = StatedPlace(state = "Rajasthan", district = "Jaipur")

    private fun savedPlace(form: StartForm, workshop: QWorkshopOption?): String? =
        form.copy(questionnaireId = "f1", artisanIds = listOf("a1")).toCreate("k", null, Instant.EPOCH, workshop).place

    private fun titleOf(form: StartForm, workshop: QWorkshopOption?): String =
        form.copy(date = LocalDate.of(2026, 12, 31)).titlePreview(workshop, emptyMap(), null)

    @Test
    fun theTownOfAWorkshopNeverStandsBesideTheAddressOfAnotherPlace() {
        val before = StartForm(statedPlace = jaipur).withWorkshop(alphaVisit)
        assertEquals("", before.place)
        assertEquals("Jaipur, Rajasthan", savedPlace(before, alphaVisit))
        assertTrue(titleOf(before, alphaVisit), "Jaipur-Rajasthan" in titleOf(before, alphaVisit))
        assertFalse("Alphapur" in titleOf(before, alphaVisit))

        val filled = StartForm().withWorkshop(alphaVisit)
        assertEquals("Alphapur", filled.place)
        val after = filled.withWhere(SessionWhere(filled.place, null, jaipur), alphaVisit)
        assertEquals("", after.place)
        assertEquals("Alphapur", after.withWhere(SessionWhere(after.place, null, StatedPlace(state = "Gujarat")), alphaVisit).place)
        val kept = after.copy(addressKept = after.addressMismatch(alphaVisit))
        assertEquals("Jaipur, Rajasthan", savedPlace(kept, alphaVisit))
        val taken = kept.withWorkshopAddress(alphaVisit)
        assertEquals("Alphapur", taken.place)
        assertEquals("Alphapur", savedPlace(taken, alphaVisit))

        val located = filled.withWhere(SessionWhere(filled.place, QSessionLocation(latitude = 26.8, longitude = 75.5, state = "Rajasthan", district = "Jaipur", village = "Bagru"), StatedPlace()), alphaVisit)
        assertEquals("Bagru, Jaipur, Rajasthan", savedPlace(located, alphaVisit))
        assertTrue("Bagru-Jaipur-Rajasthan" in titleOf(located, alphaVisit))

        assertEquals("another workshop does not bring its town either", "", after.withWorkshop(betaVisit).place)
        val fits = QWorkshopOption(id = "w4", title = "Bagru Visit", place = "Bagru", district = "Jaipur", state = "Rajasthan")
        assertEquals("one that fits does", "Bagru", after.withWorkshop(fits).place)
    }

    @Test
    fun aTypedTownIsNeverTouched() {
        val typed = StartForm(statedPlace = jaipur).let { it.withWhere(SessionWhere("Alphapur", null, jaipur), null) }
        assertEquals("Alphapur", typed.withWorkshop(alphaVisit).place)
        assertEquals("Alphapur, Jaipur, Rajasthan", savedPlace(typed.withWorkshop(alphaVisit), alphaVisit))
        assertEquals("Alphapur", typed.withWorkshop(betaVisit).withWorkshopAddress(betaVisit).place)
        val retyped = StartForm(statedPlace = jaipur).withWorkshop(alphaVisit).withWhere(SessionWhere("Alphapur", null, jaipur), alphaVisit)
        assertEquals("Alphapur", retyped.place)
        val cleared = StartForm().withWorkshop(alphaVisit).withWhere(SessionWhere("", null, StatedPlace(state = "Gujarat", district = "Kachchh")), alphaVisit)
        assertEquals("a cleared box is not filled under the finger", "", cleared.place)
        assertEquals("Betapur", cleared.withWorkshop(betaVisit).place)
    }

    @Test
    fun aDraftOpenedAgainFollowsTheSameRule() {
        val now = Instant.parse("2026-12-31T08:00:00Z")
        fun opened(form: StartForm): StartForm {
            val text = QuestionnairePortal.json.encodeToString(StoredStart.serializer(), StoredStart(now.toString(), form.copy(date = LocalDate.of(2026, 12, 31))))
            return QuestionnairePortal.json.decodeFromString(StoredStart.serializer(), text).reopened(now).withTownOf(alphaVisit)
        }
        val mixed = StartForm(workshopId = "w1", place = "Alphapur", placeFromWorkshop = "Alphapur", statedPlace = jaipur)
        assertEquals("a draft kept with the mixture loses it", "Jaipur, Rajasthan", savedPlace(opened(mixed), alphaVisit))
        val out = StartForm(statedPlace = jaipur).withWorkshop(alphaVisit)
        assertEquals("", opened(out).place)
        assertEquals("Alphapur", opened(out).withWorkshopAddress(alphaVisit).place)
        val typed = out.withWhere(SessionWhere("Alphapur", null, jaipur), alphaVisit)
        assertEquals("Alphapur", opened(typed).place)
    }

    @Test
    fun anEditedAddressTakesTheTownOfTheWorkshopWithIt() {
        val kachchh = QSessionLocation(latitude = 23.2, longitude = 69.6, state = "Gujarat", district = "Kachchh")
        val rajasthan = kachchh.copy(state = "Rajasthan", district = "Jaipur")
        val saved = SessionEdit.of("2026-12-31", null, "Alphapur", null, null, null, kachchh)
        assertEquals("", placeAfterEdit(saved, rajasthan, alphaVisit))
        assertEquals("Jaipur, Rajasthan", rajasthan.addressLine())
        assertEquals("Alphapur", placeAfterEdit(saved, kachchh, alphaVisit))
        assertEquals("Alphapur", placeAfterEdit(saved, null, alphaVisit))
        assertEquals("Alphapur", placeAfterEdit(saved, rajasthan, null))
        assertEquals("Bhuj", placeAfterEdit(saved.copy(place = "Bhuj"), rajasthan, alphaVisit))
        assertEquals("what was saved so is not changed by another edit", "Alphapur", placeAfterEdit(saved.copy(location = rajasthan), rajasthan, alphaVisit))
    }
}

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
        assertEquals("another district keeps its state", chosen, atBhuj.copy(statedPlace = chosen, addressSetBy = SetBy.HAND).withWorkshop(barmer).statedPlace)
        val pinned = atBhuj.copy(location = QSessionLocation(latitude = 23.2, longitude = 69.6, state = "Gujarat", district = "Kachchh"), pointSetBy = SetBy.PHONE)
        val moved = pinned.withWorkshop(barmer)
        assertEquals("Rajasthan", moved.location?.state)
        assertEquals("Barmer", moved.location?.district)
        assertEquals(23.2, moved.location?.latitude ?: 0.0, 0.0)
        assertNull(pinned.withWorkshop(null).location?.state)
        val device = StatedPlace(state = "West Bengal", district = "Paschim Medinipur", village = "Kharagpur", pincode = "721302")
        assertEquals(kachchh, StartForm(statedPlace = device, addressSetBy = SetBy.PHONE).withWorkshop(bhuj).statedPlace)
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
        assertEquals("only the press replaces it", "Betapur", typed.withWorkshop(betaVisit).withWorkshopAddress(betaVisit).place)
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

    @Test
    fun anAddressTypedInAnEditIsSavedWithThePlaceWhenThereAreNoCoordinates() {
        val typed = StatedPlace(state = "Gujarat", district = "Kachchh", village = "Nirona", pincode = "370001")
        val whole = "Bhuj, Nirona, Kachchh, Gujarat, 370001"
        fun sitting(place: String?, location: QSessionLocation? = null) = SessionEdit.of("2026-12-31", null, place, null, null, null, location)
        fun saved(opened: SessionEdit, address: StatedPlace, location: QSessionLocation? = opened.location, workshop: QWorkshopOption? = null) =
            opened.copy(place = editedPlace(opened, placeAfterEdit(opened, location, workshop, address), false, location, address), location = location)

        val opened = sitting("Bhuj")
        val once = saved(opened, typed)
        assertEquals(whole, once.place)
        assertEquals(whole, once.patch(4, opened).place)
        val waiting = StartForm(workshopId = "w1", questionnaireId = "f1", artisanIds = listOf("a1")).toCreate("c1", null, Instant.EPOCH)
        assertEquals(whole, once.applyTo(waiting).place)

        val again = sitting(once.place)
        assertNull("nothing typed, nothing sent", saved(again, StatedPlace()).patch(5, again).place)
        assertNull("the same address is not added twice", saved(again, typed).patch(5, again).place)
        assertEquals("Nirona, Kachchh, Gujarat, 370001", saved(sitting(null), typed).place)
        assertEquals("a village with a comma is not added twice", "Near the temple, Nirona", placeWithAddress("Near the temple, Nirona", StatedPlace(village = "Near the temple, nirona")))
        assertEquals("a place emptied by hand keeps the address", "Nirona, Kachchh, Gujarat, 370001", editedPlace(opened, "", true, null, typed))

        val point = QSessionLocation(latitude = 23.2, longitude = 69.6, state = "Gujarat", district = "Kachchh", village = "Nirona", pincode = "370001")
        val withPoint = saved(opened, StatedPlace(), point)
        assertEquals("with coordinates the place stays as it is", "Bhuj", withPoint.place)
        assertEquals(point, withPoint.patch(4, opened).location)

        val elsewhere = StatedPlace(state = "Rajasthan", district = "Jaipur")
        assertEquals("the town of the workshop never stands beside another address", "Jaipur, Rajasthan", saved(sitting("Alphapur"), elsewhere, workshop = alphaVisit).place)
        assertTrue("nothing is cut off", editedPlace(opened, "b".repeat(SESSION_PLACE_MAX), true, null, typed).endsWith("370001"))
    }

    @Test
    fun aPlaceTooLongWithItsAddressIsNamedAndNeverCut() {
        val nirona = StatedPlace(village = "Nirona")
        fun start(letters: Int) = StartForm(questionnaireId = "f1", artisanIds = listOf("a1"), place = "b".repeat(letters), placeByHand = true, statedPlace = nirona)
        val fits = start(192)
        assertEquals(200, fits.placeToSave(null).length)
        assertNull(fits.startProblem(null))
        assertTrue(fits.toCreate("c1", null, Instant.EPOCH).place!!.endsWith(", Nirona"))
        val tooLong = start(193)
        assertEquals("nothing is cut off", 201, tooLong.placeToSave(null).length)
        assertEquals("The place is too long with this address. Shorten the place.", tooLong.startProblem(null)?.let(QuestionnaireCopy::s))
        assertEquals("what is missing is said first", "start.missingForm", tooLong.copy(questionnaireId = "").startProblem(null))
        assertEquals("what was typed stays", nirona, tooLong.statedPlace)
    }

    private val byHandHere = QSessionLocation(latitude = 26.8, longitude = 75.7, capturedAt = "2026-12-31T07:59:00Z")
    private val measuredHere = byHandHere.copy(accuracy = 9.0, placeName = "GPS")

    private fun StartForm.pointed(point: QSessionLocation, by: SetBy, workshop: QWorkshopOption?): StartForm =
        withWhere(SessionWhere(place, point.withAddress(location?.stated() ?: statedPlace), statedPlace, by), workshop)

    private fun StartForm.stated(by: SetBy = SetBy.HAND, workshop: QWorkshopOption?, change: (StatedPlace) -> StatedPlace): StartForm {
        val next = change(location?.stated() ?: statedPlace)
        return withWhere(SessionWhere(place, location?.withAddress(next), if (location == null) next else statedPlace, by), workshop)
    }

    private fun parts(form: StartForm) = (form.location?.stated() ?: form.statedPlace) to form.location?.let { it.latitude to it.longitude }

    private fun keptAndOpened(form: StartForm, days: Long = 0, edit: (String) -> String = { it }): StartForm {
        val now = Instant.parse("2026-12-31T08:00:00Z")
        val text = QuestionnairePortal.json.encodeToString(StoredStart.serializer(), StoredStart(now.toString(), form.copy(date = LocalDate.of(2026, 12, 31))))
        return QuestionnairePortal.json.decodeFromString(StoredStart.serializer(), edit(text)).reopened(now.plusSeconds(days * 86_400))
    }

    @Test
    fun whatAPersonTouchedOfAnAddressIsNeverChangedByChoosingAWorkshop() {
        val byHand = linkedMapOf<String, (StartForm, QWorkshopOption?) -> StartForm>(
            "state" to { f, w -> f.stated(workshop = w) { it.copy(state = "Rajasthan", district = "") } },
            "district" to { f, w -> f.stated(workshop = w) { it.copy(district = "Patan") } },
            "village" to { f, w -> f.stated(workshop = w) { it.copy(village = "Sanganer") } },
            "pincode" to { f, w -> f.stated(workshop = w) { it.copy(pincode = "302029") } },
            "coordinates" to { f, w -> f.pointed(byHandHere, SetBy.HAND, w) },
            "all, coordinates last" to { f, w ->
                f.stated(workshop = w) { StatedPlace("Rajasthan", "Jaipur", "Sanganer", "302029") }.pointed(byHandHere, SetBy.HAND, w)
            },
            "all, coordinates first" to { f, w ->
                f.pointed(byHandHere, SetBy.HAND, w).stated(workshop = w) { StatedPlace("Rajasthan", "Jaipur", "Sanganer", "302029") }
            },
            "all, the phone measures after it" to { f, w ->
                f.stated(workshop = w) { StatedPlace("Rajasthan", "Jaipur", "Sanganer", "302029") }.pointed(measuredHere, SetBy.PHONE, w)
            },
            "a village, the phone fills the rest" to { f, w ->
                f.stated(workshop = w) { it.copy(village = "Sanganer") }.pointed(measuredHere, SetBy.PHONE, w).stated(SetBy.PHONE, w) { it.copy(pincode = "302029") }
            }
        )
        val wrong = mutableListOf<String>()
        fun same(row: String, before: StartForm, after: StartForm) {
            if (parts(before) != parts(after)) wrong += "$row: ${parts(before)} became ${parts(after)}"
        }
        byHand.forEach { (part, edit) ->
            listOf(null, alphaVisit).forEach { first ->
                val at = "$part, first ${first?.title}"
                val form = edit(StartForm().withWorkshop(first), first)
                same("$at, then Beta", form, form.withWorkshop(betaVisit))
                same("$at, then Beta and Alpha", form, form.withWorkshop(betaVisit).withWorkshop(alphaVisit))
                same("$at, then the same one again", form, form.withWorkshop(first))
                same("$at, then none", form, form.withWorkshop(null))
                val opened = keptAndOpened(form)
                same("$at, opened again, then Beta", opened, opened.withWorkshop(betaVisit))
                val old = keptAndOpened(form, edit = { it.replace(Regex(",\"(addressSetBy|pointSetBy)\":\"[A-Z]+\""), "") })
                same("$at, an old draft without marks, then Beta", old, old.withWorkshop(betaVisit))
                val nextDay = keptAndOpened(form, days = 1)
                if (parts(nextDay) != (parts(form).first to parts(form).second.takeUnless { form.pointSetBy == SetBy.PHONE })) wrong += "$at, opened on another day: ${parts(nextDay)}"
                val movedOn = form.withWorkshop(betaVisit)
                if (parts(keptAndOpened(movedOn, days = 1)).first != parts(form).first) wrong += "$at, then Beta, opened on another day: ${parts(keptAndOpened(movedOn, days = 1))}"
                if (!form.begun(emptyList(), form.date!!, first?.place)) wrong += "$at: counts as not begun"
                val state = parts(form).first.let { it.state + it.district }
                val asks = form.withWorkshop(betaVisit).addressMismatch(betaVisit) != null
                if (asks != state.isNotBlank()) wrong += "$at, then Beta: the notice asks $asks beside $state"
                if (state.isBlank() && parts(form).first.let { it.village + it.pincode }.isNotEmpty() && form.withWorkshop(betaVisit).place.isNotEmpty()) wrong += "$at: the town of Beta stands beside it"

                val taken = form.withWorkshop(betaVisit).copy(place = "Nirona", placeByHand = true).withWorkshopAddress(betaVisit)
                val measured = form.pointSetBy == SetBy.PHONE
                if (parts(taken) != (StatedPlace("Karnataka", "Dharwad") to (26.8 to 75.7).takeIf { measured })) wrong += "$at, taken: ${parts(taken)}"
                if (taken.place != "Betapur") wrong += "$at, taken: place ${taken.place}"
                if (measured && (taken.location?.capturedAt != measuredHere.capturedAt || taken.location?.accuracy != 9.0 || taken.location?.placeName != "GPS")) wrong += "$at, taken: the measured point lost its source"
                if (measured != taken.measuredBesideWorkshopAddress) wrong += "$at, taken: the page does not say where the point is from"
            }
        }
        val placed = StartForm().withWorkshop(alphaVisit).let { it.withWhere(SessionWhere("Nirona", null, it.statedPlace), alphaVisit) }
        same("a typed place, then Beta", placed, placed.withWorkshop(betaVisit))
        same("a typed place, then none", placed, placed.withWorkshop(null))
        same("a typed place, then Beta, opened on another day", placed, keptAndOpened(placed.withWorkshop(betaVisit), days = 1))
        same("a typed place, opened on another day, then Beta", placed, keptAndOpened(placed, days = 1).withWorkshop(betaVisit))
        if (placed.withWorkshop(betaVisit).place != "Nirona" || placed.withWorkshop(betaVisit).addressMismatch(betaVisit) == null) wrong += "a typed place, then Beta: ${placed.withWorkshop(betaVisit)}"
        if (savedPlace(placed.withWorkshop(betaVisit), betaVisit) != "Nirona, Kachchh, Gujarat") wrong += "a typed place, saved: ${savedPlace(placed.withWorkshop(betaVisit), betaVisit)}"
        val alone = StartForm().withWhere(SessionWhere("Nirona"), null).withWorkshop(betaVisit)
        if (alone.place != "Nirona" || alone.statedPlace != StatedPlace("Karnataka", "Dharwad")) wrong += "a typed place beside empty boxes: $alone"

        val byPhone = StartForm().pointed(measuredHere, SetBy.PHONE, null).stated(SetBy.PHONE, null) { StatedPlace("Rajasthan", "Jaipur", "", "302029") }
        if (byPhone.begun(emptyList(), byPhone.date!!, null)) wrong += "what the phone filled counts as begun"
        if (parts(byPhone.withWorkshop(betaVisit)) != (StatedPlace("Karnataka", "Dharwad") to (26.8 to 75.7))) wrong += "the phone's own address: ${parts(byPhone.withWorkshop(betaVisit))}"
        same("the phone's own address, then none", byPhone, byPhone.withWorkshop(null))
        val yesterday = keptAndOpened(byPhone, days = 1)
        if (parts(yesterday) != (StatedPlace() to null)) wrong += "yesterday's position came back: ${parts(yesterday)}"
        val ofWorkshop = StartForm().withWorkshop(alphaVisit).pointed(measuredHere, SetBy.PHONE, alphaVisit).stated(SetBy.PHONE, alphaVisit) { it.copy(pincode = "302029") }
        if (parts(keptAndOpened(ofWorkshop, days = 1)) != (StatedPlace("Gujarat", "Kachchh") to null)) wrong += "the workshop's address on another day: ${parts(keptAndOpened(ofWorkshop, days = 1))}"
        val typedOver = byPhone.pointed(byHandHere.copy(latitude = 26.9), SetBy.HAND, null)
        same("coordinates typed over a measured point, then Beta", typedOver, typedOver.withWorkshop(betaVisit))

        val saved = SessionEdit.of("2026-12-31", null, "Nirona", null, null, null, byHandHere.withAddress(jaipur.copy(village = "Sanganer", pincode = "302029")))
        if (placeAfterEdit(saved, saved.location, betaVisit) != "Nirona") wrong += "an edited session lost its place"
        assertEquals(emptyList<String>(), wrong)
    }
}

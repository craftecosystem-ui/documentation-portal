package com.fieldrepository.app.questionnaire.ui

import com.fieldrepository.app.data.Naming
import com.fieldrepository.app.questionnaire.data.QSessionLocation
import com.fieldrepository.app.ui.KeptPlace
import com.fieldrepository.app.ui.StatedPlace
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.time.Instant
import java.time.LocalDate

class StartDraftsTest {
    @get:Rule
    val folder = TemporaryFolder()

    private val now = Instant.parse("2026-12-31T08:00:00Z")
    private val today: LocalDate = now.atZone(Naming.IST).toLocalDate()
    private val kutch = StatedPlace(state = "Gujarat", district = "Kutch")
    private val pin = QSessionLocation(26.8105, 75.5466, state = "Rajasthan", district = "Jaipur", capturedAt = "2026-12-31T07:59:00Z")

    private fun file(user: String = "u1", artisans: List<String> = emptyList()) = StartDraftFile(folder.root, user, artisans, null)

    private fun form(place: StatedPlace = StatedPlace()) = StartForm(questionnaireId = "q1", date = today, artisanIds = listOf("a1"), statedPlace = place)

    @Test
    fun `a state and district chosen without a pin come back after a kill`() = runBlocking {
        val written = form(kutch).copy(note = "Second visit", guests = listOf(StartGuest("g1", "Asha")))
        file().save(StoredStart(now.toString(), written, formChosen = true))
        val back = file().load()!!
        assertEquals(written, back.reopened(now))
        assertTrue(back.formChosen)
    }

    @Test
    fun `each person and each prefilled artisan has a start of their own`() = runBlocking {
        file().save(StoredStart(now.toString(), form(kutch)))
        assertNull(file(user = "u2").load())
        assertNull(file(artisans = listOf("a1")).load())
    }

    @Test
    fun `a start that was sent or put away does not come back`() = runBlocking {
        val open = file()
        open.save(StoredStart(now.toString(), form(kutch)))
        open.clear(last = true)
        open.save(StoredStart(now.toString(), form(kutch)))
        assertNull(file().load())
    }

    @Test
    fun `a file that cannot be read is no start`() = runBlocking {
        file().save(StoredStart(now.toString(), form()))
        assertTrue(file().load() != null)
        folder.root.walkTopDown().first { it.isFile }.writeText("{")
        assertNull(file().load())
    }

    @Test
    fun `the point is taken afresh, and the state and district that went with it stay`() {
        val back = StoredStart(now.toString(), form().copy(location = pin, pointSetBy = SetBy.PHONE)).reopened(now)
        assertNull(back.location)
        assertEquals("Rajasthan", back.statedPlace.state)
        assertEquals("Jaipur", back.statedPlace.district)
    }

    @Test
    fun `on another day the day moves on and the place of that day is not taken over`() {
        val later = now.plusSeconds(86_400)
        val back = StoredStart(now.toString(), form().copy(location = pin, addressSetBy = SetBy.PHONE, pointSetBy = SetBy.PHONE)).reopened(later)
        assertEquals(today.plusDays(1), back.date)
        assertNull(back.location)
        assertTrue(back.statedPlace.isEmpty)
        assertEquals("what a person wrote stays", kutch, StoredStart(now.toString(), form(kutch)).reopened(later).statedPlace)
        val chosen = StoredStart(now.toString(), form().copy(date = today.minusDays(3))).reopened(later)
        assertEquals(today.minusDays(3), chosen.date)
    }

    @Test
    fun `an untouched sheet is not kept, a chosen state is`() {
        val untouched = StartForm(questionnaireId = "q1", date = today, place = "Bagru", location = pin, addressSetBy = SetBy.PHONE, pointSetBy = SetBy.PHONE)
        assertFalse(untouched.begun(emptyList(), today, "Bagru"))
        assertTrue(StartForm(questionnaireId = "q1", date = today, statedPlace = StatedPlace(state = "Gujarat")).begun(emptyList(), today, "Bagru"))
        assertTrue(untouched.copy(addressSetBy = SetBy.HAND).begun(emptyList(), today, "Bagru"))
        assertTrue(untouched.copy(place = "Sanganer").begun(emptyList(), today, "Bagru"))
        val theirs = StatedPlace(state = "Rajasthan", district = "Jaipur")
        val taken = untouched.copy(location = null, pointSetBy = null, statedPlace = theirs, addressFromWorkshop = theirs, addressSetBy = SetBy.WORKSHOP)
        assertFalse(taken.begun(emptyList(), today, "Bagru"))
        assertEquals(theirs, StoredStart(now.toString(), taken).reopened(now.plusSeconds(86_400)).statedPlace)
    }

    @Test
    fun `the place card writes through to the form it stands in`() {
        var where = SessionWhere("Bagru")
        val kept = KeptPlace({ where.statedPlace }, { where = where.copy(statedPlace = it) })
        kept.value = kutch
        assertEquals(SessionWhere("Bagru", null, kutch), where)
    }
}

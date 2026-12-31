package com.fieldrepository.app.ui

import com.fieldrepository.app.data.DraftValues
import com.fieldrepository.app.data.LocationRequest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class StatedPlaceStateTest {
    private val ramesh = InheritedPlace("Ramesh Chhipa", "a1", "Rajasthan", "Jaipur", "Bagru")
    private val meena = InheritedPlace("Meena Khatri", "a2", "Gujarat", "Kutch", "Ajrakhpur")

    private fun afterAKill(before: StatedPlaceState, location: LocationRequest? = null) = StatedPlaceState().apply {
        restoreFrom(DraftValues.decode(DraftValues.encode(before.kept(location))!!))
    }

    private val noAddress = InheritedPlace("Sita Devi", "a3", null, null, null)
    private val nobody = InheritedPlace("", "", null, null, null)

    private fun StatedPlaceState.inherit(from: InheritedPlace) {
        follow(from, parked)?.let { parked = it }
    }

    @Test
    fun `a state and district chosen without a pin come back, and the artisan's place does not replace them`() {
        val chosen = StatedPlaceState().apply {
            parked = StatedPlace(state = "Gujarat", district = "Kutch")
            touched = true
        }
        assertEquals("Gujarat", chosen.kept(null)["state"])
        assertEquals("Kutch", chosen.kept(null)["district"])
        val back = afterAKill(chosen)
        back.inherit(ramesh)
        assertEquals(StatedPlace(state = "Gujarat", district = "Kutch"), back.parked)
        assertTrue(back.touched)
        assertNull(back.inherited)
    }

    @Test
    fun `a state alone is a choice too`() {
        val back = afterAKill(StatedPlaceState().apply { parked = StatedPlace(state = "Rajasthan") })
        back.inherit(ramesh)
        assertEquals(StatedPlace(state = "Rajasthan"), back.parked)
    }

    @Test
    fun `where nothing was chosen the artisan's place still fills in`() {
        val back = afterAKill(StatedPlaceState())
        back.inherit(ramesh)
        assertEquals("Rajasthan", back.parked.state)
        assertEquals("Jaipur", back.parked.district)
        assertFalse(back.touched)
    }

    @Test
    fun `a place that came from one artisan is still marked so, and follows a change of artisan`() {
        val filled = StatedPlaceState().apply { inherit(ramesh) }
        val back = afterAKill(filled)
        assertEquals("Ramesh Chhipa", back.inherited!!.first.fromName)
        assertEquals(filled.parked, back.parked)
        back.inherit(meena)
        assertEquals("Gujarat", back.parked.state)
        assertEquals("Kutch", back.parked.district)
        assertEquals("Ajrakhpur", back.parked.village)
    }

    @Test
    fun `an artisan's place changed by hand stays as changed`() {
        val changed = StatedPlaceState().apply { inherit(ramesh); parked = parked.copy(state = "Gujarat", district = "Kutch"); touched = true }
        val back = afterAKill(changed)
        back.inherit(ramesh)
        assertEquals("Gujarat", back.parked.state)
        assertEquals("Kutch", back.parked.district)
    }

    @Test
    fun `with a pin the place that goes with the pin is the one kept`() {
        val pinned = LocationRequest(latitude = 23.2, longitude = 69.7, state = "Gujarat", district = "Kutch")
        val back = afterAKill(StatedPlaceState(), pinned)
        assertEquals("Gujarat", back.parked.state)
        assertEquals("Kutch", back.parked.district)
    }

    @Test
    fun `an older draft without these words changes nothing, and a saved form starts empty`() {
        val form = StatedPlaceState().apply { inherit(ramesh) }
        form.restoreFrom(null)
        form.restoreFrom(DraftValues.Unparsed)
        assertEquals("Jaipur", form.parked.district)
        val round = form.round
        form.reset()
        assertTrue(form.parked.isEmpty)
        assertNull(form.inherited)
        assertTrue(form.round > round)
    }

    @Test
    fun `an artisan without an address empties the place of the one before`() {
        for (next in listOf(noAddress, nobody)) {
            val form = StatedPlaceState().apply { inherit(ramesh); inherit(next) }
            assertTrue(form.parked.isEmpty)
            assertNull(form.inherited)
            form.inherit(meena)
            assertEquals("Kutch", form.parked.district)
        }
    }

    @Test
    fun `after a kill the place of the one before is still emptied`() {
        val back = afterAKill(StatedPlaceState().apply { inherit(ramesh) })
        back.inherit(noAddress)
        assertTrue(back.parked.isEmpty)
    }

    @Test
    fun `what the person typed or chose stays when the artisan changes`() {
        val typed = StatedPlaceState().apply { inherit(ramesh); parked = parked.copy(village = "Sanganer", pincode = "302029") }
        typed.inherit(noAddress)
        assertEquals(StatedPlace(village = "Sanganer", pincode = "302029"), typed.parked)
        val own = StatedPlaceState().apply { parked = StatedPlace(state = "Gujarat", district = "Kutch"); inherit(noAddress) }
        assertEquals(StatedPlace(state = "Gujarat", district = "Kutch"), own.parked)
    }

    @Test
    fun `a district changed by hand keeps the state it lies in`() {
        val form = StatedPlaceState().apply { inherit(ramesh); parked = parked.copy(district = "Ajmer") }
        form.inherit(noAddress)
        assertEquals(StatedPlace(state = "Rajasthan", district = "Ajmer"), form.parked)
    }

    @Test
    fun `two artisans' addresses are never mixed, nor with typed words`() {
        val form = StatedPlaceState().apply { inherit(ramesh); parked = parked.copy(village = "Sanganer") }
        form.inherit(meena)
        assertEquals(StatedPlace(village = "Sanganer"), form.parked)
        assertNull(form.inherited)
    }

    @Test
    fun `a list of artisans that has not come yet empties nothing`() {
        val back = afterAKill(StatedPlaceState().apply { inherit(ramesh) })
        back.inherit(InheritedPlace("", "a1", null, null, null))
        assertEquals("Jaipur", back.parked.district)
    }

    @Test
    fun `an address taken back is not filled in again for the same artisan`() {
        val form = StatedPlaceState().apply { inherit(ramesh); inherited = null; undone = "a1"; parked = StatedPlace() }
        val back = afterAKill(form)
        back.inherit(ramesh)
        assertTrue(back.parked.isEmpty)
        back.inherit(meena)
        assertEquals("Gujarat", back.parked.state)
    }
}

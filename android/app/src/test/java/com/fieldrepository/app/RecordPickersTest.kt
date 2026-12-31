package com.fieldrepository.app

import com.fieldrepository.app.data.ArtisanDto
import com.fieldrepository.app.ui.ArtisanColumns
import com.fieldrepository.app.ui.artisanColumns
import com.fieldrepository.app.ui.craftChangeClearsArtisan
import com.fieldrepository.app.ui.craftStaysWithoutArtisan
import com.fieldrepository.app.ui.craftsAfterArtisans
import com.fieldrepository.app.ui.craftsByHandInOlderDraft
import com.fieldrepository.app.ui.craftsChangeClearsArtisans
import com.fieldrepository.app.ui.craftsChosenByHand
import com.fieldrepository.app.ui.mergeArtisansById
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RecordPickersTest {

    private fun artisan(id: String, craftId: String?) =
        ArtisanDto(id = id, name = "Artisan $id", place = "Place", status = "APPROVED", craftId = craftId)

    @Test
    fun `a card read without a connection brings nothing of the artisan before`() {
        assertEquals(ArtisanColumns("", "", "", ""), artisanColumns(known = null))
        assertEquals(ArtisanColumns("Sita", "Bhuj", "", ""), artisanColumns(known = artisan("a2", craftId = null), cardName = "Sita", cardPlace = "Bhuj"))
        assertEquals(ArtisanColumns("Artisan a1", "Place", "weaving", ""), artisanColumns(known = artisan("a1", craftId = "weaving")))
    }

    @Test
    fun `the craft of an unticked artisan goes with them, one chosen by hand stays`() {
        val known = listOf(artisan("asha", "embroidery"), artisan("bina", null), artisan("ravi", "embroidery"), artisan("mohan", "pottery"))
        fun after(crafts: List<String>, byHand: List<String>, previous: List<String>, next: List<String>) =
            craftsAfterArtisans(crafts, byHand, previous, next, known)
        assertEquals(emptyList<String>(), after(listOf("embroidery"), emptyList(), listOf("asha"), emptyList()))
        assertEquals(emptyList<String>(), after(listOf("embroidery"), emptyList(), listOf("asha", "bina"), listOf("bina")))
        assertEquals(listOf("embroidery"), after(listOf("embroidery"), listOf("embroidery"), listOf("asha"), listOf("bina")))
        assertEquals(listOf("weaving"), after(listOf("embroidery", "weaving"), listOf("weaving"), listOf("asha"), emptyList()))
        assertEquals(listOf("embroidery"), after(listOf("embroidery"), emptyList(), listOf("asha", "ravi"), listOf("ravi")))
        assertEquals(listOf("embroidery"), after(listOf("embroidery"), emptyList(), listOf("asha"), listOf("asha", "bina")))
        assertEquals("the craft of someone not in the list is kept", listOf("weaving"), after(listOf("embroidery", "weaving"), emptyList(), listOf("asha", "off-page"), listOf("off-page")))
        assertEquals(emptyList<String>(), after(listOf("weaving"), emptyList(), listOf("off-page"), emptyList()))
        assertEquals(listOf("weaving"), craftsChosenByHand(listOf("embroidery", "weaving"), listOf("asha"), known))
    }

    @Test
    fun `a product keeps the craft only when it was not the artisan's before`() {
        assertFalse(craftStaysWithoutArtisan("asha", artisan("asha", "embroidery"), "embroidery"))
        assertFalse(craftStaysWithoutArtisan("off-page", null, "embroidery"))
        assertTrue(craftStaysWithoutArtisan("bina", artisan("bina", null), "embroidery"))
        assertTrue(craftStaysWithoutArtisan("", null, "embroidery"))
    }

    @Test
    fun `whether a product's craft was picked by hand is remembered, not guessed`() {
        assertTrue(craftStaysWithoutArtisan("asha", artisan("asha", "embroidery"), "embroidery", byHand = true))
        assertTrue(craftStaysWithoutArtisan("off-page", null, "embroidery", byHand = true))
        assertFalse(craftStaysWithoutArtisan("bina", artisan("bina", null), "embroidery", byHand = false))
    }

    @Test
    fun `a draft from before the flag keeps a craft no artisan of it has`() {
        val artisans = listOf(artisan("asha", "embroidery"))
        assertEquals(listOf("weaving"), craftsByHandInOlderDraft(listOf("embroidery", "weaving"), listOf("asha"), artisans))
        assertEquals(emptyList<String>(), craftsByHandInOlderDraft(listOf("weaving"), listOf("off-page"), artisans))
    }

    @Test
    fun `an artisan known to practise another craft is unlinked`() {
        val artisans = listOf(artisan("a1", craftId = "weaving"))
        assertTrue(craftChangeClearsArtisan(nextCraftId = "pottery", artisanId = "a1", artisans = artisans))
    }

    @Test
    fun `an artisan the picker cannot see keeps their link`() {
        val loadedPage = listOf(artisan("someone-else", craftId = "pottery"))
        assertFalse(craftChangeClearsArtisan(nextCraftId = "pottery", artisanId = "off-page", artisans = loadedPage))
        assertFalse(craftChangeClearsArtisan(nextCraftId = "blockprinting", artisanId = "off-page", artisans = loadedPage))
    }

    @Test
    fun `deselecting one craft drops only that craft's people`() {
        val artisans = listOf(artisan("weaver", craftId = "weaving"), artisan("potter", craftId = "pottery"))
        assertEquals(
            listOf("weaver"),
            craftsChangeClearsArtisans(
                nextCraftIds = listOf("pottery"),
                removedCraftIds = listOf("weaving"),
                artisanIds = listOf("weaver", "potter"),
                artisans = artisans
            )
        )
    }

    @Test
    fun `an artisan the picker cannot see keeps their link across a craft deselection`() {
        val loadedPage = listOf(artisan("someone-else", craftId = "pottery"))
        assertEquals(
            emptyList<String>(),
            craftsChangeClearsArtisans(
                nextCraftIds = listOf("pottery"),
                removedCraftIds = listOf("weaving"),
                artisanIds = listOf("off-page"),
                artisans = loadedPage
            )
        )
        assertEquals(
            emptyList<String>(),
            craftsChangeClearsArtisans(
                nextCraftIds = listOf("blockprinting"),
                removedCraftIds = listOf("pottery"),
                artisanIds = listOf("off-page"),
                artisans = loadedPage
            )
        )
    }

    @Test
    fun `an artisan with no craft recorded is never dropped by a craft change`() {
        val artisans = listOf(artisan("unfiled", craftId = null))
        assertTrue(craftChangeClearsArtisan("pottery", "unfiled", artisans))
        assertEquals(
            emptyList<String>(),
            craftsChangeClearsArtisans(
                nextCraftIds = listOf("pottery"),
                removedCraftIds = listOf("weaving"),
                artisanIds = listOf("unfiled"),
                artisans = artisans
            )
        )
    }

    @Test
    fun `a narrower answer never shortens the options`() {
        val page = listOf(artisan("editing-this-one", "weaving"))
        assertEquals(page, mergeArtisansById(page, emptyList()))
        val merged = mergeArtisansById(page, listOf(artisan("other", "pottery")))
        assertTrue(merged.any { it.id == "editing-this-one" })
    }
}

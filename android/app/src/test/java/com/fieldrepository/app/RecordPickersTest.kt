package com.fieldrepository.app

import com.fieldrepository.app.data.ArtisanDto
import com.fieldrepository.app.ui.ArtisanColumns
import com.fieldrepository.app.ui.artisanColumns
import com.fieldrepository.app.ui.craftChangeClearsArtisan
import com.fieldrepository.app.ui.craftsChangeClearsArtisans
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

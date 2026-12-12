package com.fieldrepository.app.data

import org.junit.Assert.assertEquals
import org.junit.Test

class ToolArtisansHeadFirstTest {
    private fun artisan(id: String, name: String) = ArtisanDto(id = id, name = name, place = "Moradabad", status = "APPROVED")

    private val fahim = artisan("a-fahim", "Fahim")
    private val moin = artisan("a-moin", "Moin Khan")

    private val grinder = ToolDetailDto(
        id = "cmwekvo2d03omcbtag53r4g2x",
        toolkitName = "Grinder",
        artisanId = "a-fahim",
        artisanName = "Fahim",
        place = "Moradabad",
        artisanLinks = listOf(ToolArtisanLinkDto("a-moin", moin), ToolArtisanLinkDto("a-fahim", fahim)),
    )

    @Test
    fun theAssignedListPutsTheHeadFirstEvenWhenItHasNoLinkRow() {
        val linkedOnly = listOf(moin)
        val headless = grinder.copy(artisanLinks = listOf(ToolArtisanLinkDto("a-moin", moin)))
        assertEquals(listOf("a-fahim", "a-moin"), toolArtisansHeadFirst(headless, linkedOnly).map { it.id })
        assertEquals("Fahim", toolArtisansHeadFirst(headless, linkedOnly).first().name)
        assertEquals(listOf("a-fahim", "a-moin"), toolArtisansHeadFirst(grinder, listOf(moin, fahim)).map { it.id })
        assertEquals(listOf("a-moin"), toolArtisansHeadFirst(null, listOf(moin, moin)).map { it.id })
    }
}

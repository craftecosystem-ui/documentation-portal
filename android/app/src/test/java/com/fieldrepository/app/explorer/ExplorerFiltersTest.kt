package com.fieldrepository.app.explorer

import com.fieldrepository.app.explorer.data.ExplorerActiveFilter
import com.fieldrepository.app.explorer.data.ExplorerActiveValue
import com.fieldrepository.app.explorer.data.ExplorerAppliedFilters
import com.fieldrepository.app.explorer.data.ExplorerFacet
import com.fieldrepository.app.explorer.data.ExplorerFacetKeys
import com.fieldrepository.app.explorer.data.ExplorerFacetOption
import com.fieldrepository.app.explorer.data.ExplorerFacets
import com.fieldrepository.app.explorer.data.ExplorerFilterKey
import com.fieldrepository.app.explorer.data.ExplorerFilterOption
import com.fieldrepository.app.explorer.data.ExplorerFilters
import com.fieldrepository.app.explorer.data.ExplorerPaths
import com.fieldrepository.app.explorer.data.ExplorerPeerPage
import com.fieldrepository.app.explorer.data.ExplorerPeerRow
import com.fieldrepository.app.explorer.data.ExplorerPeerTypes
import com.fieldrepository.app.explorer.data.ExplorerPortalChoices
import com.fieldrepository.app.explorer.data.ExplorerPortalOption
import com.fieldrepository.app.explorer.data.ExplorerViewFilters
import com.fieldrepository.app.explorer.ui.ExplorerOptionMatch
import com.fieldrepository.app.explorer.ui.ExplorerPeerRows
import com.fieldrepository.app.explorer.ui.ExplorerResume
import com.fieldrepository.app.explorer.ui.ExplorerTab
import com.fieldrepository.app.explorer.ui.ExplorerViewLinks
import com.fieldrepository.app.explorer.ui.PeerLoad
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ExplorerFiltersTest {
    private val bamboo = ExplorerFilters().with(ExplorerFilterKey.CRAFT, listOf("c1", "c2"), mapOf("c1" to "Bamboo", "c2" to "Clay", "c9" to "Unpicked"))

    @QFeature("X13")
    @Test fun `every dimension is a comma-separated parameter with the contract's name`() {
        val f = bamboo
            .with(ExplorerFilterKey.WORKSHOP, listOf("w1"))
            .with(ExplorerFilterKey.DESIGN_WORKSHOP, listOf("d1", "d2"))
            .with(ExplorerFilterKey.ARTISAN, listOf("a1"))
            .with(ExplorerFilterKey.MEDIA_TYPE, listOf("VIDEO", "AUDIO"))
            .with(ExplorerFilterKey.STATUS, listOf("APPROVED"))
            .with(ExplorerFilterKey.RECORDED_BY, listOf("u1"))
            .with(ExplorerFilterKey.LANGUAGE, listOf("ben"))
            .dates("2026-01-01", "2026-02-01")
        assertEquals(
            mapOf(
                "workshopIds" to "w1",
                "designWorkshopIds" to "d1,d2",
                "craftIds" to "c1,c2",
                "artisanIds" to "a1",
                "mediaTypes" to "VIDEO,AUDIO",
                "statuses" to "APPROVED",
                "recordedByIds" to "u1",
                "languages" to "ben",
                "dateFrom" to "2026-01-01",
                "dateTo" to "2026-02-01",
            ),
            f.query(),
        )
        assertTrue(f.narrowing)
        assertEquals(12, f.count)
    }

    @QFeature("X13")
    @Test fun `a saved view and a web link carry the same parameters`() {
        val saved = ExplorerViewFilters.toSaved(bamboo.with(ExplorerFilterKey.PORTAL, listOf("other")))
        assertEquals("c1,c2", saved["craftIds"])
        assertEquals("other", saved["portals"])
        val back = ExplorerViewFilters.of(saved, bamboo)
        assertEquals(setOf("c1", "c2"), back[ExplorerFilterKey.CRAFT])
        assertTrue(back.includesOther)
        assertEquals("Bamboo", back.labels["c1"])
        val legacy = ExplorerViewFilters.of(mapOf("status" to "PENDING"), ExplorerFilters())
        assertEquals(setOf("PENDING"), legacy[ExplorerFilterKey.STATUS])
        val link = ExplorerViewLinks.parse("https://portal.example.org/data?path=by-type&craftIds=c1%2Cc2&dateFrom=2026-01-01&portals=other&q=x", "https://portal.example.org")
        assertEquals(mapOf("craftIds" to "c1,c2", "dateFrom" to "2026-01-01", "portals" to "other"), link?.filters)
    }

    @QFeature("X13")
    @Test fun `a filtered folder download asks for a filtered manifest`() {
        val url = ExplorerPaths.manifest("w/bagru", "videos", mapOf("craftIds" to "c1,c2"))
        assertEquals("/api/data/manifest?stream=1&path=w%2Fbagru&include=videos&craftIds=c1%2Cc2", url)
    }

    @QFeature("X13")
    @Test fun `the record types are the contract's and every key sits in the contract's facet order`() {
        val root = generateSequence(java.io.File(".").absoluteFile) { it.parentFile }.first { java.io.File(it, "shared/data-explorer-contract.json").isFile }
        val section = Json.parseToJsonElement(java.io.File(root, "shared/data-explorer-contract.json").readText()).jsonObject["filters"]!!.jsonObject
        val params = section["params"]!!.jsonObject
        assertEquals(ExplorerFilters.RECORD_TYPES, params["recordTypes"]!!.jsonObject["values"]!!.jsonArray.map { it.jsonPrimitive.content })
        assertEquals(ExplorerFilters.TRANSCRIPT_CHOICES, params["hasTranscript"]!!.jsonObject["values"]!!.jsonArray.map { it.jsonPrimitive.content })
        ExplorerFilterKey.entries.forEach { key ->
            assertEquals(key.facet, params[key.param]!!.jsonObject["facet"]!!.jsonPrimitive.content)
            assertEquals(key.label, params[key.param]!!.jsonObject["label"]!!.jsonPrimitive.content)
        }
        val order = section["facetOrder"]!!.jsonArray.map { it.jsonPrimitive.content }
        assertEquals(order.filter { facet -> ExplorerFilterKey.entries.any { it.facet == facet } }, ExplorerFilterKey.entries.map { it.facet })
    }
}

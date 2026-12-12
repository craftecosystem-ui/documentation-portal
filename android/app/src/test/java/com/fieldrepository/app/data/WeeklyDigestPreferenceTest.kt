package com.fieldrepository.app.data

import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class WeeklyDigestPreferenceTest {
    private val json = Json { ignoreUnknownKeys = true; explicitNulls = false }

    @Test
    fun `the server's answer parses, latest included`() {
        val state = json.decodeFromString(
            WeeklyDigestPreferenceDto.serializer(),
            """{"eligible":true,"enabled":true,"emailAvailable":true,"schedule":"Mondays, 08:00 IST",
               "latest":{"id":"dg1","weekStart":"2026-10-19","waiting":4,"overdue":2,"newThisWeek":11,
                 "coverage":{"label":"Districts documented","value":41,"of":null,"percent":null,"scope":"x"}},
               "somethingNew":1}"""
        )
        assertTrue(state.eligible && state.enabled && state.emailAvailable)
        val latest = assertNotNullAndGet(state.latest)
        assertEquals("dg1", latest.id)
        assertEquals(listOf(4, 2, 11), listOf(latest.waiting, latest.overdue, latest.newThisWeek))
        assertEquals(41, latest.coverage?.value)
        assertNull(latest.coverage?.percent)
    }

    private fun <T> assertNotNullAndGet(value: T?): T {
        assertNotNull(value)
        return value!!
    }
}

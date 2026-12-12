package com.fieldrepository.app.data

import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Test

class WorkshopMappingCountsTest {
    private val json = Json { ignoreUnknownKeys = true }

    @Test
    fun theNewPayloadDecodes() {
        val plan = json.decodeFromString<WorkshopMappingPlanDto>(
            """{"workshops":[],"buckets":[],"totals":{"unassigned":5,"resolved":4,"unresolved":1,"clearCut":3,"needsReview":2,"applied":null},
               "autoMap":{"enabled":false,"runsAt":"02:00","timezone":"Asia/Kolkata","lastRunAt":null,"lastFiled":0}}"""
        )
        assertEquals(false, plan.autoMap?.enabled)
        assertEquals(2, WorkshopMappingCounts.totalNeedsReview(plan))
        assertEquals(3, WorkshopMappingCounts.totalClearCut(plan))
    }
}

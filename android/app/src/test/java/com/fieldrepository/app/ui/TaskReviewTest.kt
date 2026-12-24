package com.fieldrepository.app.ui

import com.fieldrepository.app.data.ApiClient
import com.fieldrepository.app.data.TaskDto
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TaskReviewTest {

    @Test
    fun `marking done writes SUBMITTED, never DONE`() {
        assertEquals(listOf(TASK_STATUS_IN_PROGRESS, TASK_STATUS_SUBMITTED), assigneeStatusChoices(TASK_STATUS_OPEN))
        assertEquals(listOf(TASK_STATUS_OPEN, TASK_STATUS_SUBMITTED), assigneeStatusChoices(TASK_STATUS_IN_PROGRESS))
        assertFalse(assigneeStatusChoices(TASK_STATUS_OPEN).contains(TASK_STATUS_DONE))
        assertFalse(assigneeStatusChoices(TASK_STATUS_IN_PROGRESS).contains(TASK_STATUS_DONE))
    }

    private val json: Json = ApiClient.json

    @Test
    fun `a submitted task decodes with every review field intact`() {
        val payload = """
            {
              "id": "task-9",
              "title": "Questionnaire sections C and D",
              "status": "SUBMITTED",
              "statusLabel": "Under review",
              "isAwaitingReview": true,
              "isOutstanding": true,
              "effectivePercent": 25,
              "progressSource": "derived",
              "progressLabel": "6 of 24 artisan sections recorded",
              "percentComplete": 100,
              "derivedCount": 6,
              "derivedTarget": 24,
              "derivedPercent": 25,
              "derivedArtisanCount": 12,
              "derivedBreakdown": {"pairs": 6, "unlinkedSections": 3},
              "progressCount": 0,
              "completedAt": "2026-09-10T08:15:00Z"
            }
        """.trimIndent()
        val decoded = json.decodeFromString(TaskDto.serializer(), payload)

        assertEquals("SUBMITTED", decoded.status)
        assertEquals("Under review", decoded.statusLabel)
        assertEquals(true, decoded.isAwaitingReview)
        assertEquals(true, decoded.isOutstanding)
        assertEquals(25, decoded.effectivePercent)
        assertEquals("derived", decoded.progressSource)
        assertEquals("6 of 24 artisan sections recorded", decoded.progressLabel)
        assertEquals(25, decoded.derivedPercent)
        assertEquals(12, decoded.derivedArtisanCount)
        assertEquals(3, decoded.derivedBreakdown["unlinkedSections"])

        assertEquals("Under review", taskStatusText(decoded))
        assertTrue(taskAwaitingReview(decoded))
        assertTrue(taskOutstanding(decoded))
        assertEquals(25, taskBarPercent(decoded))
        assertTrue(taskProgressIsMeasured(decoded))
        assertNotNull(taskReviewNotice(decoded))
    }
}

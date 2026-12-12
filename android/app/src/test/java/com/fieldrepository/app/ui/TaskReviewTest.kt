package com.fieldrepository.app.ui

import com.fieldrepository.app.data.ApiClient
import com.fieldrepository.app.data.TaskDto
import com.fieldrepository.app.data.TaskSummaryDto
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TaskReviewTest {

    @Test
    fun `a submission offers approval first and sending back beside it`() {
        assertEquals(
            listOf(TASK_STATUS_DONE, TASK_STATUS_IN_PROGRESS),
            taskOverrideTargets(TASK_STATUS_SUBMITTED)
        )
    }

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

    @Test
    fun `a server that has never heard of the review state still decodes`() {
        val payload = """
            {"id":"task-1","title":"Record tools","status":"IN_PROGRESS","progressCount":4,
             "targetCount":10,"percentComplete":40}
        """.trimIndent()
        val decoded = json.decodeFromString(TaskDto.serializer(), payload)

        assertEquals("", decoded.statusLabel)
        assertNull(decoded.isAwaitingReview)
        assertNull(decoded.isOutstanding)
        assertTrue(taskOutstanding(decoded))
        assertFalse(taskAwaitingReview(decoded))
        assertEquals("In progress", taskStatusText(decoded))
        assertEquals(40, taskBarPercent(decoded))
    }

    @Test
    fun `the summary card decodes from the endpoint's own shape`() {
        val payload = """
            {
              "assignee": {"id":"u1","name":"Meera Joshi","role":"RESEARCHER","roleLabel":"Researcher"},
              "workshopId": "w1",
              "taskCount": 7,
              "statusCounts": {"OPEN":2,"IN_PROGRESS":1,"SUBMITTED":3,"DONE":1,"CANCELLED":0},
              "remainingCount": 3,
              "awaitingReviewCount": 3,
              "outstandingCount": 6,
              "approvedCount": 1,
              "cancelledCount": 0,
              "overdueCount": 1,
              "dueSoonCount": 2,
              "nextDueAt": "2026-09-20T00:00:00Z",
              "percentComplete": 48,
              "measuredCount": 4,
              "derivationSkipped": false,
              "truncated": false
            }
        """.trimIndent()
        val decoded = json.decodeFromString(TaskSummaryDto.serializer(), payload)

        assertEquals(3, decoded.remainingCount)
        assertEquals(3, decoded.awaitingReviewCount)
        assertEquals(6, decoded.outstandingCount)
        assertEquals(3, decoded.statusCounts["SUBMITTED"])
        assertEquals("Meera Joshi", decoded.assignee?.name)

        val bar = taskSummaryBar(decoded)
        assertEquals(48, bar.percent)
        assertEquals("some", bar.measured)
        assertTrue(bar.caption.contains("4 of 7 counted from records"))
        assertTrue(bar.caveats.isEmpty())
        val due = taskDueSentence(decoded)!!
        assertTrue(due.startsWith("1 task is past its due date · 2 due within the next two days · next due 20 Sep"))
        assertTrue(due.endsWith("2026."))
        assertTrue(taskAwaitingReviewSentence(decoded.awaitingReviewCount)!!.startsWith("3 tasks awaiting approval"))
    }
}

package com.fieldrepository.app.ui

import com.fieldrepository.app.data.BulkApproveResponse
import com.fieldrepository.app.data.DashboardStatsMine
import com.fieldrepository.app.data.LatestReviewAnswerDto
import com.fieldrepository.app.data.PendingReviewDto
import com.fieldrepository.app.data.ReturnedListDto
import com.fieldrepository.app.data.ReviewActionRequest
import com.fieldrepository.app.data.ReviewReasonDto
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ReviewFeedbackTest {
    private val json = Json { ignoreUnknownKeys = true; explicitNulls = false; coerceInputValues = true }

    @Test
    fun `the new answers decode, and an older server's answers still do`() {
        val latest = json.decodeFromString<LatestReviewAnswerDto>(
            """{"status":"NEEDS_REVISION","canReview":false,"needsAdminApproval":false,
               "review":{"status":"NEEDS_REVISION","notes":"Add the village","reasonLabel":"Missing details","reviewerName":"Dr Rao"}}"""
        )
        assertEquals("Add the village", latest.review?.notes)
        val mine = json.decodeFromString<ReturnedListDto>(
            """{"items":[{"recordType":"artisan","id":"a1","label":"Ramesh","status":"REJECTED"}],"total":1,
               "counts":{"NEEDS_REVISION":0,"REJECTED":1}}"""
        )
        assertEquals(1, mine.counts.rejected)
        val row = json.decodeFromString<PendingReviewDto>(
            """{"recordType":"artisan","id":"a1","label":"Ramesh","resubmitted":true,"previousReview":{"notes":"Fix it"}}"""
        )
        assertTrue(row.resubmitted)
        assertEquals("Fix it", row.previousReview?.notes)
        val old = json.decodeFromString<PendingReviewDto>("""{"recordType":"artisan","id":"a1","label":"Ramesh"}""")
        assertFalse(old.resubmitted)
        assertEquals(0, json.decodeFromString<DashboardStatsMine>("""{"totalArtisans":2}""").sentBack)
        val bulk = json.decodeFromString<BulkApproveResponse>(
            """{"results":[{"recordType":"artisan","id":"a1","outcome":"APPROVED"}],"approved":1,"failed":0}"""
        )
        assertEquals(1, bulk.approved)
    }

    private val missing = ReviewReasonDto("MISSING_DETAILS", "Missing details", fixable = true)
    private val duplicate = ReviewReasonDto("DUPLICATE", "Duplicate of another record")
    private val other = ReviewReasonDto("OTHER", "Other", needsNote = true)

    @Test
    fun `a picked reason decides what Reject does, as on the web`() {
        assertEquals("NEEDS_REVISION", ReviewFeedbackCopy.refusalOutcome(missing))
        assertEquals("Send for revision", ReviewFeedbackCopy.refusalButtonLabel(missing))
        assertEquals("REJECTED", ReviewFeedbackCopy.refusalOutcome(duplicate))
        assertEquals("Reject record", ReviewFeedbackCopy.refusalButtonLabel(null))
        assertFalse(ReviewFeedbackCopy.refusalReady(null, "anything"))
        assertTrue(ReviewFeedbackCopy.refusalReady(duplicate, ""))
        assertFalse(ReviewFeedbackCopy.refusalReady(other, "  "))
        assertTrue(ReviewFeedbackCopy.refusalReady(other, "Wrong artisan"))
        assertEquals(listOf(missing), ReviewFeedbackCopy.reviseReasons(listOf(missing, duplicate, other)))
    }

    @Test
    fun `a reason travels only when picked, so an older build's body is unchanged`() {
        assertEquals("""{"notes":"x"}""", json.encodeToString(ReviewActionRequest(notes = "x")))
        assertEquals("""{"reason":"MISSING_DETAILS"}""", json.encodeToString(ReviewActionRequest(reason = "MISSING_DETAILS")))
        val reasons = json.decodeFromString<List<ReviewReasonDto>>(
            """[{"code":"MISSING_DETAILS","label":"Missing details","fixable":true,"needsNote":false}]"""
        )
        assertTrue(reasons.single().fixable)
    }
}

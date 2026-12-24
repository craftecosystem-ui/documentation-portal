package com.fieldrepository.app.ui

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

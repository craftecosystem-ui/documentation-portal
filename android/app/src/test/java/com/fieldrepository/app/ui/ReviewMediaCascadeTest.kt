package com.fieldrepository.app.ui

import com.fieldrepository.app.data.BulkApproveResponse
import com.fieldrepository.app.data.PendingReviewDto
import com.fieldrepository.app.data.QueuedReviewDecision
import com.fieldrepository.app.data.RecordMediaReviewDto
import com.fieldrepository.app.data.isUnanswered
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import retrofit2.HttpException
import retrofit2.Response

class ReviewMediaCascadeTest {
    private val json = Json { ignoreUnknownKeys = true; explicitNulls = false; coerceInputValues = true }

    @Test
    fun `the wire carries the counts, and an older server's answer still decodes`() {
        val row = json.decodeFromString<PendingReviewDto>("""{"recordType":"artisan","id":"a1","label":"Ramesh","pendingMediaCount":4}""")
        assertEquals(4, row.pendingMediaCount)
        assertEquals(0, json.decodeFromString<PendingReviewDto>("""{"recordType":"artisan","id":"a1","label":"R"}""").pendingMediaCount)
        assertEquals(5, json.decodeFromString<BulkApproveResponse>("""{"approved":2,"mediaApproved":5}""").mediaApproved)
        val media = json.decodeFromString<RecordMediaReviewDto>("""{"approvesWith":3,"rejectable":["m1","m2"]}""")
        assertEquals(3, media.approvesWith)
        assertEquals(listOf("m1", "m2"), media.rejectable)
    }

    @Test
    fun `a queued decision survives the outbox's round trip`() {
        val decision = QueuedReviewDecision("media", "m1", notes = "Blurred", reason = "DUPLICATE")
        assertEquals(decision, json.decodeFromString<QueuedReviewDecision>(json.encodeToString(decision)))
    }

    @Test
    fun `only a decision that got no answer waits in the outbox`() {
        fun http(code: Int) = HttpException(Response.error<Any>(code, "".toResponseBody()))
        assertTrue(isUnanswered(java.net.UnknownHostException("no signal")))
        assertTrue(isUnanswered(java.net.SocketTimeoutException("timeout")))
        assertTrue(isUnanswered(http(504)))
        assertFalse(isUnanswered(http(403)))
        assertFalse(isUnanswered(http(422)))
    }
}

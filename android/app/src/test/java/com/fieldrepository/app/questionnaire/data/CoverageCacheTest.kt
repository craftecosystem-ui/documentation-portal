package com.fieldrepository.app.questionnaire.data

import com.fieldrepository.app.questionnaire.QFeature
import com.fieldrepository.app.questionnaire.portal.QuestionnairePortal
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.time.Instant

@QFeature("B11")
class CoverageCacheTest {
    @get:Rule val tmp = TemporaryFolder()
    private val now = Instant.parse("2026-07-09T09:00:00Z")

    private val context = CoverageCache.CheckContext(
        sessionId = "s1", sessionKey = "c-1", rosterCount = 3, myUserId = "u4",
        sectionOfQuestion = mapOf("lin_d3" to "secD", "lin_d4" to "secD"),
        questionsOfSection = mapOf("secD" to listOf("lin_d3", "lin_d4")),
        labels = mapOf("S:secD" to "Section D", "Q:lin_d3" to "D3")
    )

    private val snapshot = QSnapshot(
        asOfSeq = "1042",
        takes = listOf(
            QSnapshotTake("r9", "s0", "a1", "S:secD", capturedAt = "2026-07-07T05:12:00Z", durationMs = 852_000, recordedBy = QUserRef("u3", "Nandini"), rosterCount = 3, sessionDate = "2026-07-07"),
            QSnapshotTake("r10", "s0", "a2", "S:secD", role = SubjectRole.PRESENT.wire, capturedAt = "2026-07-07T05:12:00Z"),
            QSnapshotTake("r11", "s5", "a3", "Q:lin_d4", capturedAt = "2026-07-02T05:00:00Z")
        )
    )

    private val serverFixture = """
        {"asOf":"2026-07-09T09:00:00Z","identical":null,
         "targets":[{"targetKey":"S:secD","label":"Section D","perArtisan":[
           {"artisanId":"a1","state":"RECORDED","viaSection":false,
            "takes":[{"recordingId":"r9","position":1,"capturedAt":"2026-07-07T05:12:00Z","estimated":false,"durationMs":852000,
                      "recordedBy":{"id":"u3","name":"Nandini"},"session":{"id":"s0","date":"2026-07-07","rosterCount":3},
                      "sameSession":false,"mine":false,"repeatReason":null}]},
           {"artisanId":"a2","state":"NOT_RECORDED","viaSection":false,"takes":[]},
           {"artisanId":"a3","state":"PARTIAL","viaSection":false,"takes":[]}]}],
         "suggestedReason":"RE_INTERVIEW"}
    """.trimIndent()

    @Test
    fun `offline check matches the server's response`() {
        val request = QCoverageCheckRequest("q_ctw3", listOf("a1", "a2", "a3"), listOf(QTargetRef(sectionId = "secD")), "s1")
        val offline = CoverageCache.checkAgainst(snapshot, request, emptyList(), context, now)
        val server = QuestionnairePortal.json.decodeFromString(QCoverageCheckResponse.serializer(), serverFixture)
        assertEquals(server, offline)
    }

    @Test
    fun `deltas fold in edits and removals and the cache survives a restart`() {
        val dir = tmp.newFolder()
        val cache = CoverageCache(dir) { now }
        cache.apply("q", "w", snapshot, delta = false)
        cache.apply("q", "w", QSnapshot("1050", takes = listOf(QSnapshotTake("r12", "s6", "a2", "S:secD")), removedRecordingIds = listOf("r9")), delta = true)
        val reopened = CoverageCache(dir) { now }
        val takes = reopened.get("q", "w")!!.snapshot.takes
        assertFalse(takes.any { it.recordingId == "r9" })
        assertTrue(takes.any { it.recordingId == "r12" })
        assertEquals("1050", reopened.get("q", "w")!!.snapshot.asOfSeq)
    }
}

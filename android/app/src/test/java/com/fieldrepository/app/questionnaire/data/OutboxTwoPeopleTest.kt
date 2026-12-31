package com.fieldrepository.app.questionnaire.data

import com.fieldrepository.app.questionnaire.QFeature
import com.fieldrepository.app.questionnaire.ui.LeaveCounts
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.time.Instant

@QFeature("B7")
class OutboxTwoPeopleTest {
    @get:Rule val tmp = TemporaryFolder()

    private val now = Instant.parse("2026-12-30T11:00:00Z")
    private val server = FakeSessionTransport()
    private lateinit var units: File
    private lateinit var audio: File
    private lateinit var outbox: SessionOutbox
    private val session = QSession(id = "s-1", clientKey = "c-1")

    @Before fun aPhoneWithAPackageOfTheReleasedApp() {
        units = tmp.newFolder("units")
        audio = tmp.newFolder("audio")
        outbox = SessionOutbox(FileSessionUnitStore(units), clock = { now })
    }

    private fun released(owner: String?, sessionId: String? = "s-1"): File {
        val take = File(audio, "k-old.m4a").apply { writeBytes(ByteArray(200)) }
        val owned = owner?.let { """"ownerUserId":"$it",""" }.orEmpty()
        val sent = sessionId?.let { """"sessionId":"$it",""" }.orEmpty()
        val state = if (sessionId == null) "PENDING" else "DONE"
        return File(units, "c-1.json").apply {
            writeText(
                """{"clientKey":"c-1",$owned"createdAt":"2026-12-30T10:00:00Z","questionnaireId":"q","workshopId":"w","steps":[""" +
                    """{"id":"st-1","kind":"SESSION","deviceTime":"2026-12-30T10:00:00Z","idempotencyKey":"i-1","bodyJson":"{\"clientKey\":\"c-1\",\"questionnaireId\":\"q\",\"workshopId\":\"w\",\"sessionDate\":\"2026-12-30\",\"startedAt\":\"2026-12-30T10:00:00Z\",\"participants\":[{\"artisanId\":\"a1\"}]}","state":"$state","attempts":0,"conflicts":[],"respondentLocalIds":[]},""" +
                    """{"id":"st-2","kind":"CLIP","deviceTime":"2026-12-30T10:01:00Z","idempotencyKey":"i-2","clip":{"clientClipKey":"k-old","localPath":"${take.invariantSeparatorsPath}","sizeBytes":200,"contentType":"audio/mp4","extension":"m4a","label":"Section A","recording":{"targets":[{"sectionId":"secA"}],"subjects":[{"artisanId":"a1"}],"deviceCapturedAt":"2026-12-30T10:01:00Z","clockOffsetMs":0,"capturedAtSource":"DEVICE","durationMs":60000,"rosterCount":1,"ackedRecordingIds":[]},"subjectArtisanIds":["a1"],"partsDone":[],"uploaded":false,"completeFailures":0},"state":"PENDING","attempts":2,"conflicts":[],"respondentLocalIds":[]}],""" +
                    """$sent"artisanIds":{},"touchedAt":"2026-12-30T10:01:00Z","savedAnswerVersions":{},"respondentIds":{}}"""
            )
        }
    }

    private fun clip(key: String) = testClip(audio, key, 200, "2026-12-30T11:01:00Z", listOf("a1"))

    @Test fun `a second person gets a package of their own, and each take goes with its recorder's sign-in`() = runBlocking {
        val first = released("asha")
        val before = first.readText()

        val own = outbox.adoptSession(session, "q", "bina")
        outbox.addClip(own.clientKey, clip("k-bina"), "bina")
        outbox.addAnswers(own.clientKey, QAnswersPut(listOf(QAnswerItem("a1", "lin1", "Bamboo", sessionId = "c-1"))))
        assertEquals("the first one's package is not touched", before, first.readText())
        assertEquals("c-1", own.session)
        assertEquals("the same package again, not a third", own.clientKey, outbox.adoptSession(session, "q", "bina").clientKey)
        assertEquals("c-1", outbox.adoptSession(session, "q", "asha").clientKey)

        assertEquals(listOf(own.clientKey), outbox.unitsOf("bina").map { it.clientKey })
        assertEquals(listOf("c-1"), outbox.unitsOf("asha").map { it.clientKey })
        assertEquals(2, outbox.waiting("bina"))
        assertEquals(1, outbox.waiting("asha"))
        assertEquals("bina", outbox.unit(own.clientKey)!!.pendingClips.single().recordedBy)

        assertEquals(0, outbox.sync(server, "bina").remaining)
        assertTrue("complete:k-bina" in server.calls && "answers" in server.calls)
        assertFalse("the first one's take waits for them", "complete:k-old" in server.calls)
        assertEquals(before, first.readText())

        outbox.sync(server, "asha")
        assertTrue("a package of the released app goes as before", "complete:k-old" in server.calls)
    }

    @Test fun `the other way round, the one who only opened the session keeps an empty package`() = runBlocking {
        val opened = outbox.adoptSession(session, "q", "bina")
        val own = outbox.adoptSession(session, "q", "asha")
        outbox.addClip(own.clientKey, clip("k-asha"), "asha")
        assertTrue(outbox.unit(opened.clientKey)!!.steps.isEmpty())
        outbox.sync(server, "bina")
        assertFalse("complete:k-asha" in server.calls)
        outbox.sync(server, "asha")
        assertTrue("complete:k-asha" in server.calls)
    }

    @Test fun `a take never lands in a package of somebody else`() = runBlocking {
        val before = released("asha").readText()
        outbox.addClip("c-1", clip("k-bina"), "bina")
        assertEquals(before, File(units, "c-1.json").readText())
        assertEquals("bina", outbox.unitFor("c-1", "bina")!!.ownerUserId)
        assertTrue(outbox.unitsOf("asha").single().ofOthers("bina"))
    }

    @Test fun `a pass ends when another person signs in under it`() = runBlocking {
        released("asha")
        var me = "asha"
        val changing = object : SessionTransport by server {
            override suspend fun presign(body: QPresignRequest) = server.presign(body).also { me = "bina" }
        }
        outbox.sync(changing, "asha") { me }
        assertFalse("the take is not completed with the second one's sign-in", server.calls.any { it.startsWith("complete:") })
        outbox.sync(server, "asha")
        assertTrue("complete:k-old" in server.calls)
    }

    @Test fun `joining by the code beside an unsent package writes nothing over it`() = runBlocking {
        val first = released("asha", sessionId = null)
        val before = first.readText()
        val payload = JoinQrPayload(clientKey = "c-1", questionnaireId = "q", workshopId = "w", sessionDate = "2026-12-30", participants = listOf("a1"))
        val own = outbox.startSession(JoinQr.sessionCreate(payload, "bina", now), "bina")
        assertEquals(before, first.readText())
        outbox.sync(server, "bina")
        outbox.sync(server, "asha")
        assertEquals("one session on the server", setOf("c-1"), server.sessionsByClientKey.keys)
        assertEquals(outbox.unit("c-1")!!.sessionId, outbox.unit(own.clientKey)!!.sessionId)
    }

    @Test fun `a package without an owner stays anybody's, but a noted take waits for its recorder`() = runBlocking {
        released(null)
        assertEquals("c-1", outbox.adoptSession(session, "q", "bina").clientKey)
        outbox.addClip("c-1", clip("k-bina"), "bina")
        assertEquals("only what this person may send counts", 0, outbox.sync(server, "asha").remaining)
        assertTrue("complete:k-old" in server.calls)
        assertFalse("complete:k-bina" in server.calls)
        assertTrue(outbox.unit("c-1")!!.ofOthers("asha"))
        outbox.sync(server, "bina")
        assertTrue("complete:k-bina" in server.calls)
        assertNotNull(outbox.unit("c-1"))
    }

    @Test fun `the line for another account's work is the one of the register`() {
        assertEquals(
            "1 entry captured on this phone by another account. Sign in as them to send it — nothing has been deleted.",
            QuestionnaireCopy.heldForAnotherAccount(1)
        )
        assertTrue(QuestionnaireCopy.heldForAnotherAccount(3).startsWith("3 entries captured") && "send them" in QuestionnaireCopy.heldForAnotherAccount(3))
    }

    @Test fun `leaving a session that records always asks, and no page stops the recorder by going away`() {
        assertTrue(LeaveCounts.of(null, recording = true).asks)
        assertFalse(LeaveCounts.of(null, recording = false).asks)
        val screens = listOf("src/main/java", "app/src/main/java", "android/app/src/main/java").map(::File).first { it.isDirectory }
            .walkTopDown().filter { it.extension == "kt" && "RecordingService.stop(" in it.readText() }.toList()
        assertTrue(screens.any { it.name == "SessionWorkspace.kt" })
        screens.forEach { file ->
            val left = file.readText().split("onDispose {").drop(1).map { it.substringBefore("\n        }") }
            assertTrue("${file.name} stops the recorder without a word", left.none { "RecordingService.stop(" in it })
        }
    }
}

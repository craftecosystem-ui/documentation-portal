package com.fieldrepository.app.forms

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class FormOwnersTest {
    @get:Rule val folder = TemporaryFolder()

    private class Server : FormTransport {
        val calls = mutableListOf<String>()
        private var n = 0
        override suspend fun createForm(idempotencyKey: String, body: QFormCreate): String = "F${++n}".also { calls += "form:${body.title}:$idempotencyKey" }
        override suspend fun createSection(idempotencyKey: String, body: QSectionCreate): String = "S${++n}".also { calls += "section:${body.code}@${body.questionnaireId}:$idempotencyKey" }
        override suspend fun createQuestion(idempotencyKey: String, body: QQuestionCreate): String = "Q${++n}".also { calls += "question:${body.prompt}@${body.sectionId}:$idempotencyKey" }
    }

    private fun file(text: String): File = folder.newFile("questionnaire-forms-outbox.json").apply { writeText(text) }

    private fun outboxOf(file: File) = FormAuthoringOutbox(FileFormQueueStore(file))

    @Test
    fun `a file from 0_0_12 is read and sent for the account that wrote it, with the keys it was given`() = runBlocking {
        val file = file(FROM_0_0_12)
        val outbox = outboxOf(file)
        val server = Server()
        assertEquals(listOf("Dye workshop"), outbox.localForms("asha").map { it.title })
        assertEquals("asha", outbox.localForms("asha").single().ownerId)
        assertEquals(1, outbox.localForms("asha").single().questionCount)

        assertEquals("another account sees none of it", emptyList<QForm>(), outbox.localForms("binod"))
        assertEquals(1, outbox.othersWaiting("binod"))
        assertEquals(0, outbox.sync(server, "binod").sent)
        assertTrue(server.calls.isEmpty())
        assertEquals(3, outbox.queue().steps.size)

        assertEquals(3, outbox.sync(server, "asha").sent)
        assertEquals(listOf("form:Dye workshop:key-form", "section:D@F1:key-section", "question:Which dye?@S2:key-question"), server.calls)
        assertTrue(outbox.queue().steps.isEmpty())
        assertEquals("what was sent earlier is still known", "F-earlier", outbox.resolveFormId("local-form-earlier"))
    }

    @Test
    fun `a file from 0_0_12 without an owner is sent as before`() = runBlocking {
        val outbox = outboxOf(file(FROM_0_0_12.replace("\"ownerUserId\":\"asha\",", "")))
        assertEquals(0, outbox.othersWaiting("binod"))
        assertEquals(3, outbox.sync(Server(), "binod").sent)
    }

    @Test
    fun `two people on one phone each see and send only their own, after an older file and after a restart`() = runBlocking {
        val file = file(FROM_0_0_12)
        val mine = outboxOf(file).queueForm(QFormCreate("Loom survey"), "binod")
        val section = outboxOf(file).queueSection(mine, "L", "Looms", null, "binod")
        outboxOf(file).queueQuestion(section, "How many looms?", null, isRequired = false, sortOrder = null, ownerUserId = "binod")

        val outbox = outboxOf(file)
        assertEquals("the older steps still belong to the account of the file", "asha", outbox.queue().ownerUserId)
        assertEquals(listOf("Loom survey"), outbox.localForms("binod").map { it.title })
        assertEquals("binod", outbox.localForms("binod").single().ownerId)
        assertEquals(listOf("Dye workshop"), outbox.localForms("asha").map { it.title })
        assertEquals(1, outbox.othersWaiting("asha"))
        assertEquals(1, outbox.othersWaiting("binod"))

        val server = Server()
        val pass = outbox.sync(server, "binod")
        assertEquals(3, pass.sent)
        assertEquals("only one's own is counted", 0, pass.remaining)
        assertEquals(listOf("form:Loom survey", "section:L@F1", "question:How many looms?@S2"), server.calls.map { it.substringBeforeLast(":") })
        assertEquals("the other account's form waits untouched", 3, outbox.queue().steps.size)
        assertEquals(3, outbox.sync(server, "asha").sent)
        assertEquals(0, outbox.othersWaiting("binod"))
    }

    @Test
    fun `nobody retries or discards what another account captured`() = runBlocking {
        val outbox = outboxOf(file(FROM_0_0_12.replaceFirst("\"state\":\"PENDING\"", "\"state\":\"FAILED\"")))
        val form = outbox.queue().steps.first { it.kind == FormStepKind.FORM }
        outbox.discard(form.id, "binod")
        outbox.retry(form.id, "binod")
        assertEquals(3, outbox.queue().steps.size)
        assertEquals(StepState.FAILED, outbox.queue().steps.first { it.id == form.id }.state)
        outbox.retry(form.id, "asha")
        assertEquals(StepState.PENDING, outbox.queue().steps.first { it.id == form.id }.state)
        outbox.discard(form.id, "asha")
        assertTrue(outbox.queue().steps.isEmpty())
    }

    @Test
    fun `a refused form says why, is kept, and goes when it is tried again after the right was given`() = runBlocking {
        val file = file(FROM_0_0_12)
        val outbox = outboxOf(file)
        var allowed = false
        val server = Server()
        val gate = object : FormTransport by server {
            override suspend fun createForm(idempotencyKey: String, body: QFormCreate): String =
                if (allowed) server.createForm(idempotencyKey, body) else throw PermanentStepFailure("Questionnaire management access required")
        }
        assertEquals(1, outbox.sync(gate, "asha").failed)
        val form = outboxOf(file).localForms("asha").single()
        assertEquals("Questionnaire management access required", outboxOf(file).refusals("asha")[form.id])
        assertEquals(emptyMap<String, String>(), outbox.refusals("binod"))
        assertEquals("Not sent: Questionnaire management access required. It stays on this phone.", FormsCopy.notSent("Questionnaire management access required"))
        assertEquals("nothing written is lost", 3, outbox.queue().steps.size)

        allowed = true
        outbox.retryForm(form.id, "binod")
        assertEquals(0, outbox.sync(gate, "asha").sent)
        outbox.retryForm(form.id, "asha")
        assertEquals(emptyMap<String, String>(), outbox.refusals("asha"))
        assertEquals(3, outbox.sync(gate, "asha").sent)
    }

    @Test
    fun `a refused question is told on its form`() = runBlocking {
        val outbox = FormAuthoringOutbox(InMemoryFormQueueStore())
        val server = Server()
        val gate = object : FormTransport by server {
            override suspend fun createQuestion(idempotencyKey: String, body: QQuestionCreate): String = throw PermanentStepFailure("Too long")
        }
        val local = outbox.queueForm(QFormCreate("Loom survey"), "asha")
        val section = outbox.queueSection(local, "L", "Looms", null, "asha")
        outbox.queueQuestion(section, "How many looms?", null, isRequired = false, sortOrder = null, ownerUserId = "asha")
        outbox.sync(gate, "asha")
        assertEquals(mapOf(outbox.resolveFormId(local) to "Too long"), outbox.refusals("asha"))
    }

    @Test
    fun `sections added to a form on the server belong to whoever added them`() = runBlocking {
        val outbox = FormAuthoringOutbox(InMemoryFormQueueStore())
        outbox.queueSection("F9", "A", "Asha's", null, "asha")
        outbox.queueSection("F9", "B", "Binod's", null, "binod")
        assertEquals(listOf("Asha's"), outbox.pendingSectionsOf("F9", "asha").map { it.title })
        assertEquals(listOf("Binod's"), outbox.pendingSectionsOf("F9", "binod").map { it.title })
        val server = Server()
        outbox.sync(server, "binod")
        assertEquals(listOf("section:B@F9"), server.calls.map { it.substringBeforeLast(":") })
    }

    @Test
    fun `a pass stops when the account changes, and nobody signed in sends nobody's work`() = runBlocking {
        val outbox = outboxOf(file(FROM_0_0_12))
        val server = Server()
        assertEquals(0, outbox.sync(server, null).sent)
        assertEquals(1, outbox.sync(server, "asha") { server.calls.isEmpty() }.sent)
        assertEquals(2, outbox.queue().pending.size)
    }

    @Test
    fun `a file received by one account can still be added by another`() = runBlocking {
        val outbox = outboxOf(file(FROM_0_0_12))
        val bundle = FormBundle(form = FormBundleForm(title = "Received"), bundleId = "bundle-seen")
        assertNull("added in 0.0.12", outbox.queueBundle(bundle, "asha"))
        assertNotNull(outbox.queueBundle(bundle, "binod"))
        assertNull(outbox.queueBundle(bundle, "binod"))
    }

    @Test
    fun `a file that cannot be read is put aside, not written over`() = runBlocking {
        val file = file("""{"ownerUserId":"asha","steps":[{""")
        outboxOf(file).queueForm(QFormCreate("New"), "asha")
        val aside = folder.root.listFiles()!!.single { ".damaged-" in it.name }
        assertEquals("""{"ownerUserId":"asha","steps":[{""", aside.readText())
        assertFalse(file.readText() == aside.readText())
    }

    @Test
    fun `the line says how many and whose sign-in sends them`() {
        assertEquals("1 entry captured on this phone by another account. Sign in as them to send it — nothing has been deleted.", FormsCopy.heldForOthers(1))
        assertEquals("2 entries captured on this phone by another account. Sign in as them to send them — nothing has been deleted.", FormsCopy.heldForOthers(2))
    }

    private companion object {
        val FROM_0_0_12 = """
            {"ownerUserId":"asha","steps":[
            {"id":"step-form","kind":"FORM","localId":"local-form-1","idempotencyKey":"key-form","bodyJson":"{\"title\":\"Dye workshop\",\"kind\":\"WORKSHOP_INTERVIEW\"}","createdAt":"2026-12-30T05:00:00Z","state":"PENDING","attempts":0},
            {"id":"step-section","kind":"SECTION","localId":"local-section-1","parentId":"local-form-1","idempotencyKey":"key-section","bodyJson":"{\"questionnaireId\":\"local-form-1\",\"code\":\"D\",\"title\":\"Dyes\"}","createdAt":"2026-12-30T05:01:00Z","state":"PENDING","attempts":0},
            {"id":"step-question","kind":"QUESTION","localId":"local-question-1","parentId":"local-section-1","idempotencyKey":"key-question","bodyJson":"{\"sectionId\":\"local-section-1\",\"prompt\":\"Which dye?\",\"isRequired\":true}","createdAt":"2026-12-30T05:02:00Z","state":"PENDING","attempts":1}
            ],"ids":{"local-form-earlier":"F-earlier"},"bundleIds":["bundle-seen"]}
        """.trimIndent()
    }
}

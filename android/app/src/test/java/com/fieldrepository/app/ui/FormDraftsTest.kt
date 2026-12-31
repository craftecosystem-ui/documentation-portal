package com.fieldrepository.app.ui

import androidx.compose.runtime.mutableStateOf
import com.fieldrepository.app.data.DraftFiles
import com.fieldrepository.app.data.FormDraftFile
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.onCompletion
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

class FormDraftsTest {
    private val root: File = Files.createTempDirectory("form-drafts-test").toFile()

    @After
    fun cleanUp() {
        root.deleteRecursively()
    }

    private inner class OpenForm(private val recordId: String?) {
        val name = mutableStateOf("")
        val draft = FormDraft("tool", recordId, "u1").also { it.bind("name", name) }

        init {
            draft.arrived(DraftFiles.waiting(root, "u1", "tool", recordId))
        }

        fun type(text: String) {
            name.value = text
            draft.dirty = true
            draft.label = text
            DraftFiles.write(root, "u1", draft.file())
        }

        fun offered(): Set<String> = draft.offers.map { it.label }.toSet()

        fun proceed(label: String) {
            draft.take(offer(label))?.let { DraftFiles.write(root, "u1", it) }
        }

        fun discard(label: String) {
            val unwanted = offer(label)
            draft.dismiss(unwanted)
            DraftFiles.delete(root, "u1", "tool", unwanted.recordKey)
        }

        private fun offer(label: String): FormDraftFile = draft.offers.single { it.label == label }
    }

    private fun kept(): Set<String> = DraftFiles.all(root, "u1").map { it.label }.toSet()

    private fun typedBesideAnOlderDraft(recordId: String?) {
        OpenForm(recordId).type("Old chisel")
        val second = OpenForm(recordId)
        assertEquals(setOf("Old chisel"), second.offered())
        second.type("New mallet")
        assertEquals(setOf("Old chisel", "New mallet"), OpenForm(recordId).offered())
    }

    @Test
    fun `words typed beside an unanswered draft are offered with it after the app was killed`() {
        listOf(null, "tool1").forEach { recordId ->
            typedBesideAnOlderDraft(recordId)
            root.listFiles()?.forEach { it.deleteRecursively() }
        }
    }

    @Test
    fun `continue brings one back, keeps what was typed and goes on under the same draft`() {
        listOf(null, "tool1").forEach { recordId ->
            typedBesideAnOlderDraft(recordId)
            val form = OpenForm(recordId)
            form.type("Third")
            form.proceed("Old chisel")
            assertEquals("Old chisel", form.name.value)
            assertEquals(setOf("Third", "New mallet"), form.offered())
            form.type("Old chisel, mended")
            assertEquals(setOf("Third", "New mallet", "Old chisel, mended"), kept())
            form.proceed("Third")
            assertEquals("Third", form.name.value)
            assertEquals(setOf("Third", "New mallet", "Old chisel, mended"), OpenForm(recordId).offered())
            root.listFiles()?.forEach { it.deleteRecursively() }
        }
    }

    @Test
    fun `discard and a saved record remove one draft only`() {
        listOf(null, "tool1").forEach { recordId ->
            typedBesideAnOlderDraft(recordId)
            val form = OpenForm(recordId)
            form.type("Third")
            form.discard("Old chisel")
            assertEquals("Third", form.name.value)
            assertEquals(setOf("Third", "New mallet"), kept())
            DraftFiles.delete(root, "u1", "tool", form.draft.forget())
            assertEquals(setOf("New mallet"), kept())
            form.type("Fourth")
            assertEquals(setOf("New mallet", "Fourth"), kept())
            root.listFiles()?.forEach { it.deleteRecursively() }
        }
        assertTrue(kept().isEmpty())
    }

    @Test
    fun `somebody who types without a pause is saved while they type`() = runBlocking {
        val saved = mutableListOf<Int>()
        val typing = flow<Int?> { for (letter in 1..60) { emit(letter); delay(20) } }
        var savedWhileTyping = 0
        typing.onCompletion { savedWhileTyping = saved.size }.savedAtPauses(pauseMillis = 400, longestMillis = 300) { saved += it }
        assertTrue("saved $savedWhileTyping times while typing", savedWhileTyping >= 2)
        assertEquals("the last letter is saved too", 60, saved.last())
    }

    @Test
    fun `a pause saves once, and a form that is not changed saves nothing`() = runBlocking {
        val saved = mutableListOf<String>()
        flow<String?> { emit(null); emit("a"); emit("ab"); delay(200); emit(null) }.savedAtPauses(50, 5_000) { saved += it }
        assertEquals(listOf("ab"), saved)
    }

    @Test
    fun `a draft from before a field was kept fills it from the rest`() {
        val crafts = mutableStateOf(listOf("mine"))
        val byHand = mutableStateOf(emptyList<String>())
        val draft = FormDraft("tool", null, "u1").also { it.bind("craftIds", crafts); it.bind("craftsByHand", byHand) }
        draft.whenOlderLacks("craftsByHand") { byHand.value = crafts.value }
        val whole = draft.snapshot()
        draft.restore(whole - "craftsByHand")
        assertEquals(listOf("mine"), byHand.value)
        byHand.value = listOf("else")
        draft.restore(whole)
        assertEquals("what the draft holds is not guessed", emptyList<String>(), byHand.value)
    }
}

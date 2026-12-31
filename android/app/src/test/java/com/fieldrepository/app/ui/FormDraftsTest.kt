package com.fieldrepository.app.ui

import androidx.compose.runtime.mutableStateOf
import com.fieldrepository.app.data.DraftFiles
import com.fieldrepository.app.data.FormDraftFile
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
}

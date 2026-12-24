package com.fieldrepository.app.ui

import com.fieldrepository.app.ui.richtext.BlockKind
import com.fieldrepository.app.ui.richtext.Mark
import com.fieldrepository.app.ui.richtext.RichBlock
import com.fieldrepository.app.ui.richtext.RichDoc
import com.fieldrepository.app.ui.richtext.RichSpan
import com.fieldrepository.app.ui.richtext.richTextOpsSelfCheck
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class RecordProseTest {

    @Test
    fun `the ported rich text operations pass their own self-check`() {
        assertEquals(emptyList<String>(), richTextOpsSelfCheck())
    }

    private fun paragraph(text: String, vararg marks: Mark): RichBlock =
        RichBlock(spans = listOf(RichSpan(text, marks.toSet())))

    @Test
    fun `an unformatted answer is stored as the prose it is`() {
        val typed = "The warp is sized with rice paste.\nIt dries for two days before the loom."
        val stored = recordStoredFromDoc(recordDocFromStored(typed))
        assertEquals(typed, stored)
    }

    @Test
    fun `a formatted answer is stored as a document and reopens with its marks`() {
        val bolded = RichDoc(listOf(paragraph("the warp is sized", Mark.BOLD)))
        val stored = recordStoredFromDoc(bolded)
        assertTrue("expected a serialised document, got: $stored", stored!!.startsWith("{\"blocks\""))

        val reopened = recordDocFromStored(stored)
        assertEquals(setOf(Mark.BOLD), reopened.blocks.single().spans.single().marks)
        assertEquals("the warp is sized", reopened.blocks.single().text)
    }

    @Test
    fun `saving twice changes nothing, formatted or not`() {
        val values = listOf(
            "plain prose in a notes box",
            "two\nlines of it",
            recordStoredFromDoc(RichDoc(listOf(RichBlock(kind = BlockKind.BULLET_ITEM, spans = listOf(RichSpan("cotton"))))))!!,
            recordStoredFromDoc(RichDoc(listOf(paragraph("bold", Mark.BOLD))))!!,
        )
        for (value in values) {
            val once = recordStoredFromDoc(recordDocFromStored(value))
            val twice = recordStoredFromDoc(recordDocFromStored(once.orEmpty()))
            assertEquals("unstable round trip for: $value", once, twice)
        }
    }

    @Test
    fun `a corrupt document is read as the text it is rather than as nothing`() {
        val truncated = "{\"blocks\": [{\"kind\": \"PARA"
        val doc = recordDocFromStored(truncated)
        assertTrue(doc.blocks.isNotEmpty())
        assertTrue(doc.blocks.first().text.contains("blocks"))
    }

    @Test
    fun `a stored value reads as the plain text the backend and the web give`() {
        var dir: java.io.File? = java.io.File("").absoluteFile
        while (dir != null && !java.io.File(dir, "shared/rich-text-vectors.json").isFile) dir = dir.parentFile
        val vectors = kotlinx.serialization.json.Json.parseToJsonElement(
            java.io.File(requireNotNull(dir) { "shared/rich-text-vectors.json was not found" }, "shared/rich-text-vectors.json").readText()
        ) as kotlinx.serialization.json.JsonObject
        val rows = vectors.getValue("plain") as kotlinx.serialization.json.JsonArray
        for (row in rows) {
            row as kotlinx.serialization.json.JsonObject
            val case = (row.getValue("case") as kotlinx.serialization.json.JsonPrimitive).content
            val stored = (row.getValue("stored") as kotlinx.serialization.json.JsonPrimitive).content
            val plain = (row.getValue("plain") as kotlinx.serialization.json.JsonPrimitive).content
            assertEquals(case, plain, recordPlainFromStored(stored))
        }
    }
}

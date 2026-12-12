package com.offlinetracer.export

import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class PdfWriterTest {

    private fun text(bytes: ByteArray) = String(bytes, Charsets.ISO_8859_1)

    private fun variants(): List<Pair<String, ByteArray>> = listOf(
        "unscaled" to Exporter.export(Fixtures.document(), null, ExportOptions(ExportFormat.PDF)),
        "scaled" to Exporter.export(Fixtures.document(), null, ExportOptions(ExportFormat.PDF, mmPerPx = 0.25)),
        "bare" to Exporter.export(Fixtures.emptyDocument(), null, ExportOptions(ExportFormat.PDF, includeMetadata = false)),
    )

    @Test
    fun everyXrefEntryIsTwentyBytesAndPointsAtItsObject() {
        for ((name, bytes) in variants()) {
            val pdf = text(bytes)
            assertTrue(pdf.startsWith("%PDF-1.4\n"), name)
            assertTrue(pdf.endsWith("%%EOF\n"), name)
            val startxref = Regex("startxref\n(\\d+)\n%%EOF\n$").find(pdf)!!.groupValues[1].toInt()
            assertTrue(pdf.startsWith("xref\n", startxref), "$name startxref")
            val header = Regex("xref\n0 (\\d+)\n").find(pdf, startxref)!!
            val count = header.groupValues[1].toInt()
            val table = header.range.last + 1
            assertEquals("0000000000 65535 f \n", pdf.substring(table, table + 20), name)
            for (n in 1 until count) {
                val entry = pdf.substring(table + 20 * n, table + 20 * n + 20)
                assertTrue(Regex("\\d{10} 00000 n \n").matches(entry), "$name entry $n: $entry")
                val offset = entry.substring(0, 10).toInt()
                assertTrue(pdf.startsWith("$n 0 obj\n", offset), "$name object $n at $offset")
            }
            assertTrue(pdf.startsWith("trailer\n<< /Size $count /Root 1 0 R", table + 20 * count), name)
        }
    }
}

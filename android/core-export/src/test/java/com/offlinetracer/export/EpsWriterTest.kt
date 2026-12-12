package com.offlinetracer.export

import kotlin.math.ceil
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class EpsWriterTest {

    private fun text(bytes: ByteArray) = String(bytes, Charsets.US_ASCII)

    private fun variants(): List<Pair<String, ByteArray>> = listOf(
        "unscaled" to Exporter.export(Fixtures.document(), null, ExportOptions(ExportFormat.EPS)),
        "scaled" to Exporter.export(Fixtures.document(), null, ExportOptions(ExportFormat.EPS, mmPerPx = 0.25)),
        "bare" to Exporter.export(Fixtures.emptyDocument(), null, ExportOptions(ExportFormat.EPS, includeMetadata = false)),
    )

    @Test
    fun theDscHeaderComesFirstAndCloses() {
        for ((name, bytes) in variants()) {
            assertTrue(bytes.all { it in 0..127 }, "$name is seven-bit")
            val lines = text(bytes).trimEnd('\n').split("\n")
            assertEquals("%!PS-Adobe-3.0 EPSF-3.0", lines[0], name)
            val end = lines.indexOf("%%EndComments")
            assertTrue(end > 0, name)
            for (line in lines.subList(1, end)) assertTrue(line.startsWith("%%"), "$name header line $line")
            for (key in listOf("%%BoundingBox: ", "%%HiResBoundingBox: ", "%%LanguageLevel: ", "%%Pages: 1")) {
                assertEquals(1, lines.subList(1, end).count { it.startsWith(key) }, "$name $key")
            }
            assertTrue(lines.indexOf("%%BeginProlog") > end, name)
            assertTrue(lines.indexOf("%%EndProlog") > lines.indexOf("%%BeginProlog"), name)
            assertTrue(lines.indexOf("%%Page: 1 1") > lines.indexOf("%%EndProlog"), name)
            assertEquals("%%EOF", lines.last(), name)
            assertEquals(lines.count { it == "gsave" }, lines.count { it == "grestore" }, name)
        }
    }
}

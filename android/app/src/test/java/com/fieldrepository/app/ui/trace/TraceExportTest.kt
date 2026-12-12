package com.fieldrepository.app.ui.trace

import com.offlinetracer.export.ExportFormat
import com.offlinetracer.export.Exporter
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TraceExportTest {

    @Test
    fun everyOfferedFormatIsOneTheEngineOrThePlatformCanWrite() {
        TRACE_EXPORT_FORMATS.forEach { row ->
            val format = ExportFormat.entries.firstOrNull { it.name == row.engineFormat }
            assertNotNull("${row.id} names no engine format", format)
            assertTrue("${row.id} names a format the engine refuses", Exporter.supports(format!!))
            assertEquals("${row.id} disagrees with the engine about its extension", format.extension, row.extension)
            assertEquals("${row.id} disagrees with the engine about its MIME type", format.mimeType, row.mime)
            assertEquals("${row.id} disagrees with the engine about being vector", format.isVector, row.isVector)
        }
    }

    @Test
    fun theSanitiserRemovesWhatMediaStoreRefusesAndKeepsTheSpace() {
        assertEquals("Ikat_Bandha-line-art.svg", traceExportFileName("Ikat:Bandha.jpg", "svg"))
        assertEquals("Bandha-line-art.svg", traceExportFileName("Ikat/Bandha.jpg", "svg"))
        assertEquals("sheet 3-line-art.svg", traceExportFileName("sheet 3.jpg", "svg"))
    }
}

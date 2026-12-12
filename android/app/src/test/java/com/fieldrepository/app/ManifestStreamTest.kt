package com.fieldrepository.app

import com.fieldrepository.app.data.DatasetFileDto
import com.fieldrepository.app.data.ManifestLines
import com.fieldrepository.app.data.ManifestStream
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.Reader
import java.io.StringReader

class ManifestStreamTest {

    private val json = Json {
        ignoreUnknownKeys = true
        explicitNulls = false
        isLenient = true
        coerceInputValues = true
    }

    private fun lines(body: String) = ManifestLines(StringReader(body), json, DatasetFileDto.serializer())

    @Test
    fun `the streamed media type is recognised with and without a charset`() {
        assertTrue(ManifestStream.isNdjson("application/x-ndjson"))
        assertTrue(ManifestStream.isNdjson("application/x-ndjson; charset=utf-8"))
        assertTrue(ManifestStream.isNdjson("Application/X-NDJSON"))
    }

    @Test
    fun `a manifest is decoded one entry at a time`() {
        var maxLive = 0
        val body = (1..500).joinToString("\n") { """{"path":"f$it.jpg","url":"https://s3/$it"}""" }
        val gate = object : Reader() {
            private val inner = StringReader(body)
            var served = 0
                private set

            override fun read(cbuf: CharArray, off: Int, len: Int): Int {
                val n = inner.read(cbuf, off, len)
                if (n > 0) served += n
                return n
            }

            override fun close() = inner.close()
        }

        var consumed = 0
        val reader = ManifestLines(gate, json, DatasetFileDto.serializer())
        for (entry in reader.entries()) {
            consumed++
            if (consumed == 1) maxLive = gate.served
            assertEquals("f$consumed.jpg", entry.path)
        }

        assertEquals(500, consumed)
        assertTrue(
            "the decoder read $maxLive of ${body.length} characters before yielding entry 1",
            maxLive < body.length
        )
    }

    @Test
    fun `one unreadable line loses that file and not the download`() {
        val reader = lines(
            """
            {"path":"a.txt","content":"first"}
            {"path":"b.jpg",  <-- this line is damage
            {"path":"c.txt","content":"third"}
            """.trimIndent()
        )

        val paths = reader.entries().map { it.path }.toList()

        assertEquals(listOf("a.txt", "c.txt"), paths)
        assertEquals(1, reader.unreadable)
    }
}

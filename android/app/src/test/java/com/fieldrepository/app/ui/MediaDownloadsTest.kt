package com.fieldrepository.app.ui

import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.LocalDateTime

class MediaDownloadsTest {
    private val now = LocalDateTime.of(2026, 3, 7, 9, 5, 2)

    @Test
    fun localMediaFileName() {
        val rows = listOf(
            Triple("field-recording-1757000000000.webm", "audio/webm", "field-recording-1757000000000.webm"),
            Triple("IMG_0042.JPG", "image/jpeg", "IMG_0042.JPG"),
            Triple("Interview notes.pdf", "application/pdf", "Interview notes.pdf"),
            Triple("Section B clip", "audio/mp4", "Section B clip.m4a"),
            Triple("mystery", "", "mystery"),
            Triple("trailing.", "image/png", "trailing..png"),
            Triple("a/b:c*d?.jpg", "image/jpeg", "a_b_c_d_.jpg"),
            Triple(".hidden.png", "image/png", "hidden.png"),
            Triple("", "audio/webm;codecs=opus", "voice-note-2026-03-07-090502.webm"),
            Triple(null, "audio/mp4", "voice-note-2026-03-07-090502.m4a"),
            Triple("   ", "image/jpeg", "media-2026-03-07-090502.jpg"),
            Triple(null, null, "media-2026-03-07-090502.bin")
        )
        rows.forEach { (name, mime, expected) ->
            assertEquals("for $name + $mime", expected, localMediaFileName(name, mime, now))
        }
    }
}

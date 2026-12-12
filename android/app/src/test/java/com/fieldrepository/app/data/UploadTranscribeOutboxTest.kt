package com.fieldrepository.app.data

import com.fieldrepository.app.questionnaire.QFeature
import com.fieldrepository.app.transcript.data.TranscribeChoices
import kotlinx.serialization.json.Json
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Test

class UploadTranscribeOutboxTest {
    @After fun forgetChoices() = TranscribeChoices.clear()

    private val json = Json { ignoreUnknownKeys = true }

    @QFeature("F6")
    @Test fun `the choice survives the outbox round trip`() {
        val original = PendingMedia(
            localPath = "/data/user/0/app/files/outbox/abc",
            originalFilename = "clip.mp4",
            mimeType = "video/mp4",
            mediaType = "VIDEO",
            processing = listOf("TRANSCRIPTION"),
        )
        val back = json.decodeFromString(PendingMedia.serializer(), json.encodeToString(PendingMedia.serializer(), original))
        assertEquals(listOf("TRANSCRIPTION"), back.processing)
    }
}

package com.fieldrepository.app.ui

import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TranscriptionSettingsTest {
    private val json = Json { ignoreUnknownKeys = true; explicitNulls = false; coerceInputValues = true }

    private val providers = listOf(
        TranscriptionProviderRowDto(id = "elevenlabs", name = "ElevenLabs", enabled = true, configured = true),
        TranscriptionProviderRowDto(id = "deepgram", name = "Deepgram", enabled = true, configured = false),
        TranscriptionProviderRowDto(id = "muse", name = "Meta Muse", enabled = false, configured = false)
    )

    @Test
    fun aBodyWithoutThePauseReadsAsPaused() {
        val state = json.decodeFromString(TranscriptionStateDto.serializer(), """{"providers":[]}""")
        assertTrue(state.paused)
    }

    @Test
    fun switchingAProviderSendsTheWholeDisabledList() {
        assertEquals(listOf("deepgram", "muse"), transcriptionDisabledAfter(providers, "deepgram", false))
        assertEquals(emptyList<String>(), transcriptionDisabledAfter(providers, "muse", true))
    }
}

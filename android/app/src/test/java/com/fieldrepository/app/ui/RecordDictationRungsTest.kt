package com.fieldrepository.app.ui

import com.fieldrepository.app.speech.SpeechPackPlace
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RecordDictationRungsTest {

    private val phone = RecordDictationConditions(
        languageLabel = "Hindi",
        onDeviceEngine = true,
        networkRecogniser = true,
        online = true,
        deviceRefusedLanguage = false,
    )

    @Test
    fun `without a speech pack the phone's own recognisers run as before`() {
        assertEquals(
            listOf(RecordDictationRung.ON_DEVICE_PACK, RecordDictationRung.NETWORK_RECOGNISER),
            recordDictationRungs(phone),
        )
    }

    @Test
    fun `a ready pack goes first and the phone's recognisers stay behind it`() {
        assertEquals(
            listOf(
                RecordDictationRung.APP_SPEECH_PACK,
                RecordDictationRung.ON_DEVICE_PACK,
                RecordDictationRung.NETWORK_RECOGNISER,
            ),
            recordDictationRungs(phone.copy(speechPack = SpeechPackPlace.FIRST)),
        )
    }

    @Test
    fun `a pack that is not to go first writes when nothing else can`() {
        assertEquals(
            listOf(
                RecordDictationRung.ON_DEVICE_PACK,
                RecordDictationRung.NETWORK_RECOGNISER,
                RecordDictationRung.APP_SPEECH_PACK,
            ),
            recordDictationRungs(phone.copy(speechPack = SpeechPackPlace.LAST)),
        )
        assertEquals(
            listOf(RecordDictationRung.APP_SPEECH_PACK),
            recordDictationRungs(
                phone.copy(speechPack = SpeechPackPlace.LAST, onDeviceEngine = false, networkRecogniser = false),
            ),
        )
    }

    @Test
    fun `without a signal the sentence names the pack only when there is one to fetch`() {
        val offline = phone.copy(online = false, deviceRefusedLanguage = true)
        assertTrue("speech pack" in recordDictationNothingLeftSentence(offline.copy(packToFetch = true)))
        assertFalse("speech pack" in recordDictationNothingLeftSentence(offline))
    }

    @Test
    fun `Urdu and Assamese are offered only with their pack`() {
        assertEquals(RECORD_DICTATION_LANGUAGES, recordDictationChoices(setOf("hi-IN")))
        assertEquals(
            listOf("as-IN", "ur-IN"),
            recordDictationChoices(setOf("as-IN", "ur-IN")).map { it.tag } - RECORD_DICTATION_LANGUAGES.map { it.tag }.toSet(),
        )
    }
}

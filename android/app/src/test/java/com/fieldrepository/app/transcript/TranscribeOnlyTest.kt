package com.fieldrepository.app.transcript

import com.fieldrepository.app.transcript.TranscriptContractTest.Companion.json
import com.fieldrepository.app.transcript.data.AudioIsolationEnvelope
import com.fieldrepository.app.transcript.data.EnglishNotice
import com.fieldrepository.app.transcript.data.Transcript
import com.fieldrepository.app.transcript.data.TranscriptStrings
import com.fieldrepository.app.transcript.data.TranscriptionSwitchBody
import com.fieldrepository.app.transcript.data.TranslationStatus
import com.fieldrepository.app.transcript.data.switches
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TranscribeOnlyTest {
    @Test fun `the switches carry the transcribe only choice both ways`() {
        val on = json.decodeFromString(AudioIsolationEnvelope.serializer(), """{"transcribeOnly":true}""")
        assertEquals(true, on.switches().transcribeOnly)
        val off = json.decodeFromString(AudioIsolationEnvelope.serializer(), """{"transcribeOnly":false}""")
        assertEquals(false, off.switches().transcribeOnly)
        assertNull("an older server says nothing, so no choice is drawn", AudioIsolationEnvelope().switches().transcribeOnly)
        val body = json.parseToJsonElement(
            json.encodeToString(TranscriptionSwitchBody.serializer(), TranscriptionSwitchBody(transcribeOnly = true))
        ).jsonObject
        assertEquals("true", body["transcribeOnly"].toString())
        assertFalse("autoTranscribeVideo" in body)
    }
}

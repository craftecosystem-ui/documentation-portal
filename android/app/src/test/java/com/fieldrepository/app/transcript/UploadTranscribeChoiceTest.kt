package com.fieldrepository.app.transcript

import com.fieldrepository.app.questionnaire.QFeature
import com.fieldrepository.app.transcript.TranscriptContractTest.Companion.json
import com.fieldrepository.app.transcript.TranscriptContractTest.Companion.repoRoot
import com.fieldrepository.app.transcript.data.AudioIsolationEnvelope
import com.fieldrepository.app.transcript.data.BackfillView
import com.fieldrepository.app.transcript.data.TranscribeChoices
import com.fieldrepository.app.transcript.data.TranscriptAudio
import com.fieldrepository.app.transcript.data.TranscriptStrings
import com.fieldrepository.app.transcript.data.TranscriptionSwitchBody
import com.fieldrepository.app.transcript.data.UploadPolicy
import com.fieldrepository.app.transcript.data.UploadTranscribe
import com.fieldrepository.app.transcript.data.switches
import com.fieldrepository.app.transcript.ui.backfillEstimateText
import kotlinx.serialization.json.jsonObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class UploadTranscribeChoiceTest {
    @After fun forgetChoices() = TranscribeChoices.clear()

    @QFeature("F2")
    @Test fun `every audio and video file starts unticked and only a ticked one asks for transcription`() {
        assertEquals(emptyList<String>(), TranscribeChoices.processingFor("content://a/1", "video/mp4"))
        assertEquals(emptyList<String>(), TranscribeChoices.processingFor("content://a/2", "AUDIO"))
        TranscribeChoices.set("content://a/1", true)
        assertEquals(listOf("TRANSCRIPTION"), TranscribeChoices.processingFor("content://a/1", "video/mp4"))
        assertEquals(emptyList<String>(), TranscribeChoices.processingFor("content://a/2", "AUDIO"))
        TranscribeChoices.set("content://a/3", true)
        assertEquals(emptyList<String>(), TranscribeChoices.processingFor("content://a/3", "image/jpeg"))
        assertFalse(UploadTranscribe.eligible("application/pdf"))
        assertTrue(UploadTranscribe.eligible("VIDEO") && UploadTranscribe.eligible("audio/mp4"))
    }

    @QFeature("F5")
    @Test fun `the backfill ships off and is only switched on with the estimate confirmed`() {
        assertFalse(AudioIsolationEnvelope().switches().backfill.enabled)
        val on = json.parseToJsonElement(
            json.encodeToString(TranscriptionSwitchBody.serializer(), TranscriptionSwitchBody(transcriptBackfill = true, confirmBackfill = true))
        ).jsonObject
        assertEquals("true", on["confirmBackfill"].toString())
        assertEquals("true", on["transcriptBackfill"].toString())
        assertFalse("autoTranscribeVideo" in on)
        val view = json.decodeFromString(
            BackfillView.serializer(),
            """{"estimate":{"recordings":12,"hours":3.25,"costUsd":0.81},"progress":{"enabled":false}}""",
        )
        assertEquals("12 files, about 3.3 h, about \$0.81", backfillEstimateText(view.estimate!!.recordings, view.estimate.hours, view.estimate.costUsd))
    }
}

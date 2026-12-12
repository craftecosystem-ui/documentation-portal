package com.fieldrepository.app.questionnaire.ui

import com.fieldrepository.app.questionnaire.QFeature
import com.fieldrepository.app.questionnaire.data.QArtisanOption
import com.fieldrepository.app.questionnaire.data.QConfig
import com.fieldrepository.app.questionnaire.data.QFormOption
import com.fieldrepository.app.questionnaire.data.QSubjects
import com.fieldrepository.app.questionnaire.data.QWorkshopOption
import com.fieldrepository.app.questionnaire.data.QuestionnaireCopy
import com.fieldrepository.app.questionnaire.data.RespondentKind
import com.fieldrepository.app.questionnaire.portal.QuestionnairePortal
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant
import java.time.LocalDate

class StartSheetRulesTest {
    @QFeature("B36")
    @Test fun `with no answer from the server v2 reads as off, and its switches have safe defaults`() {
        val config = QuestionnairePortal.json.decodeFromString(QConfig.serializer(), "{}")
        assertFalse(config.v2Enabled)
        assertTrue("transcription ships paused", config.transcriptionPaused)
        assertEquals(80, config.noteMaxChars)
        assertTrue(QuestionnairePortal.json.decodeFromString(QConfig.serializer(), """{"v2Enabled":true,"portal":"designer-portal"}""").v2Enabled)
    }

    @Test fun `the session files under the design workshop on this portal`() {
        val create = StartForm(workshopId = "dw1", questionnaireId = "f1", artisanIds = listOf("a1")).toCreate("c3", null, Instant.EPOCH)
        if (QuestionnairePortal.FILES_UNDER_DESIGN_WORKSHOP) {
            assertEquals("dw1", create.designWorkshopId); assertNull(create.workshopId)
        } else {
            assertEquals("dw1", create.workshopId); assertNull(create.designWorkshopId)
        }
        assertEquals(QuestionnaireCopy.s("guest.someoneElse"), "Someone else")
    }
}

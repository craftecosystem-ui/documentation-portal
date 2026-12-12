package com.fieldrepository.app.questionnaire.ui

import com.fieldrepository.app.questionnaire.QFeature
import com.fieldrepository.app.questionnaire.data.QGrid
import com.fieldrepository.app.questionnaire.data.QGridCell
import com.fieldrepository.app.questionnaire.data.QGridSection
import com.fieldrepository.app.questionnaire.data.QSnapshotTake
import com.fieldrepository.app.questionnaire.data.QuestionnaireCopy
import com.fieldrepository.app.questionnaire.portal.QuestionnairePortal
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CoverageMarksTest {
    @QFeature("B13")
    @Test fun `the server's grid decodes with its overrides and the source of each cell`() {
        val grid = QuestionnairePortal.json.decodeFromString(QGrid.serializer(), """
            {"questionnaireId":"f","artisans":[{"artisanId":"a1","name":"Giriraj"}],"respondents":[{"respondentId":"g1","name":"Ravi","subjectKey":"R:g1"}],
             "sections":[{"sectionId":"secA","code":"A","title":"Respondent","cells":[
               {"artisanId":"a1","subjectKey":"A:a1","state":"RECORDED","takes":1,"covered":2,"total":2,"needsDecision":false,"override":"NEEDS_REDO","source":"RECORDED","recordedCount":2,"typedOnlyCount":0,"addRecording":false},
               {"respondentId":"g1","subjectKey":"R:g1","state":"NOT_RECORDED","takes":0,"covered":2,"total":2,"needsDecision":false,"override":null,"source":"TYPED","recordedCount":0,"typedOnlyCount":2,"addRecording":true}]}]}
        """.trimIndent())
        assertEquals("NEEDS_REDO", grid.cell("secA", "a1")?.override)
        assertEquals("TYPED", grid.cell("secA", "R:g1")?.source)
        assertEquals(mapOf("a1" to "Giriraj", "R:g1" to "Ravi"), grid.names)
    }
}

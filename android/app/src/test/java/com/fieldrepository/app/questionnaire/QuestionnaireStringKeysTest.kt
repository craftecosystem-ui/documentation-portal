package com.fieldrepository.app.questionnaire

import com.fieldrepository.app.questionnaire.data.QuestionnaireCopy
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class QuestionnaireStringKeysTest {
    @Test fun `a release build shows words for a missing key instead of crashing`() {
        val before = QuestionnaireCopy.strict
        try {
            QuestionnaireCopy.strict = false
            assertEquals("Not There", QuestionnaireCopy.t("notThere"))
            assertEquals("Not There", QuestionnaireCopy.s("battery.notThere"))
            QuestionnaireCopy.strict = true
            assertTrue(runCatching { QuestionnaireCopy.t("notThere") }.isFailure)
        } finally {
            QuestionnaireCopy.strict = before
        }
    }
}

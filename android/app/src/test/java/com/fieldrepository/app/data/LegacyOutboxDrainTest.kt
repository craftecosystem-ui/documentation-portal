package com.fieldrepository.app.data

import org.junit.Assert.assertEquals
import org.junit.Test

class LegacyOutboxDrainTest {
    private fun legacy(type: String, failure: String? = null) = PendingEntry(
        id = "e-$type-${failure ?: "ok"}", type = type, payloadJson = "{}", label = "Interview", createdAt = "2026-10-17T10:00:00Z", failure = failure
    )

    @Test
    fun `refused legacy entries and other record types never hold the new queue`() {
        assertEquals(0, com.fieldrepository.app.questionnaire.portal.QuestionnairePortal.legacyQuestionnaireEntries(listOf(legacy("questionnaire", failure = "refused"), legacy("product"))))
        assertEquals(1, com.fieldrepository.app.questionnaire.portal.QuestionnairePortal.legacyQuestionnaireEntries(listOf(legacy("questionnaireinterview"))))
    }
}

package com.fieldrepository.app.ui

import com.fieldrepository.app.data.InterviewResponseDto
import com.fieldrepository.app.data.QuestionnaireQuestionDto
import com.fieldrepository.app.data.QuestionnaireSectionDto
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class QuestionnaireEditRevealTest {

    @Test
    fun `a section the record answers is opened, and its neighbour is not`() {
        val reveal = sectionsToRevealOnEdit(
            sections = listOf(section("s-a", "A", "a1", "a2"), section("s-b", "B", "b1")),
            responses = listOf(answered("a2", "Since my grandfather's time.")),
            sectionsWithSavedMedia = emptySet(),
            alreadyRevealed = emptySet(),
        )
        assertEquals(
            "the section holding a recorded answer must open on an edit — a collapsed header over a " +
                "researcher's own words is the whole of the reported defect",
            setOf("s-a"),
            reveal,
        )
    }

    @Test
    fun `a recorded answer is shown even while the hide toggle is on`() {
        assertTrue(
            "an edit carrying a typed answer must SHOW it. Leaving it hidden puts the words in the " +
                "form's state and nothing on the screen, which is indistinguishable from losing them.",
            answerBoxVisible(hideAnswers = true, recordedAnswer = "About forty years."),
        )
        assertFalse(
            "a question the record never answered keeps the toggle's behaviour — the capture screen " +
                "is meant to be a record button and nothing else, and that choice is the reader's",
            answerBoxVisible(hideAnswers = true, recordedAnswer = null),
        )
        assertFalse(
            "a blank stored answer is not an answer",
            answerBoxVisible(hideAnswers = true, recordedAnswer = "   "),
        )
        assertTrue(
            "with the toggle off every box is drawn, answered or not — unchanged behaviour",
            answerBoxVisible(hideAnswers = false, recordedAnswer = null),
        )
    }

    private fun section(id: String, code: String, vararg questionIds: String) = QuestionnaireSectionDto(
        id = id,
        code = code,
        title = "Section $code",
        sortOrder = 1,
        questions = questionIds.mapIndexed { index, questionId ->
            QuestionnaireQuestionDto(
                id = questionId,
                sectionId = id,
                sectionCode = code,
                sectionTitle = "Section $code",
                prompt = "Question ${index + 1}",
                sortOrder = index + 1,
            )
        },
    )

    private fun answered(questionId: String, text: String) =
        InterviewResponseDto(questionId = questionId, answerText = text)
}

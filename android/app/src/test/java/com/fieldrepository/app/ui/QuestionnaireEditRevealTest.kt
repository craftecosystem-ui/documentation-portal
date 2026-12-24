package com.fieldrepository.app.ui

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class QuestionnaireEditRevealTest {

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
}

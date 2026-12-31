package com.fieldrepository.app.ui

import com.fieldrepository.app.data.InterviewResponseDto
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class InterviewAnswersTest {

    private val main = repoSource(
        "android/app/src/main/java/com/fieldrepository/app/MainActivity.kt",
        "src/main/java/com/fieldrepository/app/MainActivity.kt",
    )

    @Test
    fun `answers restored before the questions have come are kept`() {
        val typed = InterviewAnswers()
        typed["q1"] = "Forty years"
        val reopened = InterviewAnswers()
        reopened.fromDraft(typed.toDraft()!!)
        assertEquals("Forty years", reopened["q1"])
        reopened["q2"] = "Bagru"
        val again = InterviewAnswers()
        again.fromDraft(reopened.toDraft()!!)
        assertEquals("Forty years", again["q1"])
        assertEquals("Bagru", again["q2"])
    }

    @Test
    fun `an edit opens with the saved answers and a cleared answer stays cleared`() {
        val answers = InterviewAnswers(listOf(InterviewResponseDto(questionId = "q1", answerText = "Forty years")))
        assertEquals("Forty years", answers["q1"])
        answers["q1"] = ""
        assertEquals("", answers["q1"])
        assertEquals("", InterviewAnswers().signature())
    }

    @Test
    fun `the questions of the chosen questionnaire are fetched when others are shown`() {
        assertEquals("b", sectionsToFetch(isEdit = false, chosen = "b", shown = "a"))
        assertEquals("b", sectionsToFetch(isEdit = false, chosen = "b", shown = null))
        assertNull(sectionsToFetch(isEdit = false, chosen = "a", shown = "a"))
        assertNull(sectionsToFetch(isEdit = false, chosen = null, shown = "a"))
        assertNull(sectionsToFetch(isEdit = true, chosen = "b", shown = "a"))
    }

    @Test
    fun `answers are not taken anew when the list of questions changes`() {
        assertTrue(main.contains("val answers = remember(editing) { InterviewAnswers("))
    }

    @Test
    fun `a new artisan's photographs and workshop are bound before the draft is offered`() {
        val form = main.substringAfter("internal fun ArtisanForm(").substringBefore("private fun WorkshopForm(")
        val offered = form.indexOf("DraftOfferCard(draft)")
        assertTrue(offered > 0)
        assertTrue(form.indexOf("media.draftInto(draft, \"media\")") in 1 until offered)
        assertTrue(form.indexOf("workshop.draftInto(draft)") in 1 until offered)
    }
}

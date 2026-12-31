package com.fieldrepository.app.ui

import com.fieldrepository.app.data.ArtisanDetailDto
import com.fieldrepository.app.data.QuestionnaireQuestionUpdateRequest
import kotlinx.serialization.encodeToString
import com.fieldrepository.app.data.CraftDto
import com.fieldrepository.app.data.QuestionnaireQuestionDto
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.time.LocalDate

class InterviewPrefillTest {

    private val ramesh = ArtisanDetailDto(
        id = "a1",
        name = "Ramesh Chhipa",
        place = "Bagru",
        gender = "Male",
        phone = "",
        email = "ramesh@example.org",
        experienceYears = 22,
        craft = CraftDto(id = "c1", name = "Block printing"),
    )

    private fun q(id: String, code: String, n: Int, prompt: String, field: String? = null) =
        QuestionnaireQuestionDto(id = id, sectionCode = code, sectionTitle = code, prompt = prompt, sortOrder = n, artisanField = field)

    private val today = LocalDate.of(2026, 10, 17)

    @Test
    fun `a mapped question is answered from the artisan's field`() {
        val fills = artisanPrefill(
            listOf(q("q1", "B", 1, "Years in the craft", field = "experienceYears"), q("q2", "B", 2, "Gender", field = "gender")),
            ramesh, interviewer = "Asha", today = today
        )
        assertEquals(mapOf("q1" to "22", "q2" to "Male"), fills)
    }

    @Test
    fun `the shared vectors agree, when this checkout carries them`() {
        val file = generateSequence(File(".").absoluteFile) { it.parentFile }
            .map { File(it, "shared/transcript-answer-vectors.json") }
            .firstOrNull { it.isFile } ?: return
        val rows = Json.parseToJsonElement(file.readText()).jsonObject["vectors"] as JsonArray
        rows.forEach { row ->
            val o = row.jsonObject
            assertEquals(o["answer"]!!.jsonPrimitive.content, transcriptAnswerText(o["transcript"]!!.jsonPrimitive.content))
        }
    }

    @Test
    fun `an untouched mapping is left out of the builder save, a changed one is sent`() {
        assertNull(artisanFieldUpdate(null, ""))
        assertNull(artisanFieldUpdate("craft", "craft"))
        assertEquals("gender", artisanFieldUpdate(null, "gender"))
        assertEquals("cleared", "", artisanFieldUpdate("craft", ""))
        val json = Json { encodeDefaults = false; explicitNulls = false }
        val body = json.encodeToString(QuestionnaireQuestionUpdateRequest(prompt = "P", isActive = true, artisanField = artisanFieldUpdate(null, "")))
        assertTrue("a plain prompt save keeps the old body shape", !body.contains("artisanField"))
    }

    @Test
    fun `the place of the artisan before does not stay for the next, a typed one does`() {
        assertEquals("Patan", placeAfterArtisan("Bhuj", "Bhuj", "Patan"))
        assertEquals("", placeAfterArtisan("Bhuj", "Bhuj", ""))
        assertEquals("Ajrakhpur", placeAfterArtisan("Ajrakhpur", "Bhuj", "Patan"))
        assertEquals("Ajrakhpur", placeAfterArtisan("Ajrakhpur", null, ""))
    }

    @Test
    fun `a workshop left without a questionnaire of its own gives the default back`() {
        assertEquals("standard", questionnaireAfterWorkshop("bound", left = "bound", default = "standard"))
        assertEquals("one's own choice stays", "chosen", questionnaireAfterWorkshop("chosen", left = "bound", default = "standard"))
        assertEquals("bound", questionnaireAfterWorkshop("bound", left = null, default = "standard"))
    }

    @Test
    fun `the artisan before is let go while the next one is still being fetched`() {
        assertEquals(true, artisanLeft("asha", "bina"))
        assertEquals(true, artisanLeft("asha", null))
        assertEquals(false, artisanLeft("asha", "asha"))
        assertEquals("a draft put back keeps its place", false, artisanLeft(null, "asha"))
    }
}

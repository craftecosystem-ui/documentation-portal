package com.fieldrepository.app.ui

import com.fieldrepository.app.data.QuestionnaireInterviewCreateRequest
import com.fieldrepository.app.data.QuestionnaireResponseRequest
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class QuestionnaireFormWiringTest {

    private data class Wiring(val contractKey: String, val wireKey: String, val seed: String)

    private val fieldWiring = listOf(
        Wiring("title", "title", "editing?.title"),
        Wiring("place", "place", "editing?.place"),
        Wiring("language", "language", "editing?.language"),
        Wiring("workshop", "workshopId", "editing?.workshopId"),
        Wiring("questionnaireId", "questionnaireId", "editing?.questionnaireId"),
        Wiring("status", "status", "editing?.status"),
        Wiring("artisans", "artisanIds", "editing?.artisans"),
        Wiring("notes", "notes", "editing?.notes"),
    )

    private fun contractKeys(): List<String> {
        val contract = Json.parseToJsonElement(
            repoSource(
                "shared/questionnaire-form-contract.json",
                "../shared/questionnaire-form-contract.json",
            )
        ).jsonObject
        return contract["fields"]!!.jsonArray.map { it.jsonObject["key"]!!.jsonPrimitive.content }
    }

    @Test
    fun `this suite knows about exactly the fields the contract declares`() {
        assertEquals(
            "shared/questionnaire-form-contract.json and this file's `fieldWiring` table disagree " +
                "about which fields this form has. Add the row (with the wire key the request body " +
                "uses and the expression an edit seeds it from) or remove it — a field with no row " +
                "is a field nothing below checks.",
            contractKeys().sorted(),
            fieldWiring.map { it.contractKey }.sorted(),
        )
    }

    @Test
    fun `every contract field survives serialisation on both spellings`() {
        val filled = QuestionnaireInterviewCreateRequest(
            title = "Interview with Ram Kumar",
            place = "Bagru",
            language = "Kutchi, and some Gujarati",
            notes = "Two sittings; the second ran long.",
            status = "APPROVED",
            artisanIds = listOf("artisan-1", "artisan-2"),
            responses = listOf(QuestionnaireResponseRequest(questionId = "q1", answerText = "yes")),
            workshopId = "workshop-3",
            questionnaireId = "instrument-revised",
            recordedAt = "2026-09-16T09:30:00Z",
        )
        val outbox = Json { ignoreUnknownKeys = true; encodeDefaults = true }
        val wire = Json { ignoreUnknownKeys = true; explicitNulls = false; isLenient = true }
        listOf("the outbox spelling" to outbox, "the wire spelling" to wire).forEach { (name, json) ->
            val encoded = json.encodeToString(filled)
            fieldWiring.forEach { field ->
                assertTrue(
                    "$name of QuestionnaireInterviewCreateRequest does not carry \"${field.wireKey}\" " +
                        "(contract field \"${field.contractKey}\"). The form fills it and the JSON " +
                        "does not have it, so it never reaches the server: $encoded",
                    encoded.contains("\"${field.wireKey}\""),
                )
            }
        }
    }
}

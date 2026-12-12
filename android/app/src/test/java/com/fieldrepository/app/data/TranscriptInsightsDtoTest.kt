package com.fieldrepository.app.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TranscriptInsightsDtoTest {

    private val full = """
        {"mediaId":"m1","state":"READY","stale":false,"canEdit":true,"canRegenerate":true,"error":null,
         "insight":{"id":"i1","version":2,"sourceLanguage":"hi",
           "summaryLines":["One.","Two."],
           "quotes":[{"original":"मिट्टी रात भर भिगोई जाती है।","english":"The mud is soaked overnight.","speaker":"Artisan"}],
           "translation":{"status":"COMPLETED","text":"We do dabu printing.","note":null},
           "provenance":{"provider":"openai","modelId":"gpt-6-luna","modelVersion":null,
                         "promptVersion":"transcript-insights/1","generatedAt":"2026-10-30T10:00:00Z"},
           "edited":null,"futureField":1}}
    """.trimIndent()

    private fun decode(text: String) = ApiClient.json.decodeFromString(TranscriptInsightViewDto.serializer(), text)

    @Test
    fun `a full answer decodes`() {
        val view = decode(full)
        val insight = view.insight!!
        assertEquals(2, insight.version)
        assertEquals(listOf("One.", "Two."), insight.summaryLines)
        assertEquals("Artisan", insight.quotes.single().speaker)
        assertTrue(TranscriptInsightStates.isShown(view))
        assertTrue(TranscriptInsightStates.hasTranslation(insight))
        assertEquals(
            "Machine-generated · gpt-6-luna · 30 Oct",
            TranscriptInsightStates.provenanceLine(insight) { "30 Oct" }
        )
    }
}

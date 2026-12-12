package com.fieldrepository.app.data

import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CrossPortalHandsetTest {
    private val json = Json { ignoreUnknownKeys = true }

    @Test
    fun theConsentNamesEverythingTheLookupSends() {
        val description = SharingConsentCopy.description(null)
        for (item in listOf("phone number", "address", "place", "craft", "date of birth", "Pehchan card")) {
            assertTrue("consent lacks: $item", description.contains(item))
        }
        assertTrue(SharingConsentCopy.description("name and phone number").contains("look up their name and phone number."))
        assertEquals(
            "x",
            json.decodeFromString(CrossPortalStatusDto.serializer(), """{"enabled":true,"sharedFields":"x"}""").sharedFields,
        )
        assertNull(json.decodeFromString(CrossPortalStatusDto.serializer(), """{"enabled":true}""").sharedFields)
    }

    @Test
    fun acceptingSendsTheEditOrTheDraftAsWritten() {
        val pending = listOf(AnswerDraftDto("d1", "q1", "s1", "As drafted"), AnswerDraftDto("d2", "q2", "s1", "Second"))
        val answers = AnswerDrafts.answersToAccept(pending, mapOf("q2" to "Edited"))
        assertEquals(listOf("As drafted", "Edited"), answers.map { it.answerText })
    }

    @Test
    fun theWireShapesDecode() {
        val list = json.decodeFromString(
            AnswerDraftListDto.serializer(),
            """{"items":[{"id":"d1","questionId":"q1","sectionId":"s1","draftText":"x","status":"PENDING","provider":"anthropic"}],"transcripts":[{"id":"m1","name":"a.webm"}]}""",
        )
        assertEquals("q1", list.items.single().questionId)
        val response = json.decodeFromString(InterviewResponseDto.serializer(), """{"questionId":"q1","answerOrigin":"MACHINE_SUGGESTED"}""")
        assertEquals("MACHINE_SUGGESTED", response.answerOrigin)
        assertNull(json.decodeFromString(InterviewResponseDto.serializer(), """{"questionId":"q1"}""").answerOrigin)
    }
}

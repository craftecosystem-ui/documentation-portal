package com.fieldrepository.app.questionnaire.ui

import com.fieldrepository.app.questionnaire.QFeature
import com.fieldrepository.app.questionnaire.portal.QuestionnairePortal
import com.fieldrepository.app.questionnaire.data.QDecideRequest
import com.fieldrepository.app.questionnaire.data.QFileMediaRequest
import com.fieldrepository.app.questionnaire.data.QInbox
import com.fieldrepository.app.questionnaire.data.QRecording
import com.fieldrepository.app.questionnaire.data.QSubject
import com.fieldrepository.app.questionnaire.data.QSubjectPatch
import com.fieldrepository.app.questionnaire.data.QTarget
import com.fieldrepository.app.questionnaire.data.QTargetRef
import com.fieldrepository.app.questionnaire.ui.InboxSection
import com.fieldrepository.app.questionnaire.ui.inboxSections
import com.fieldrepository.app.questionnaire.ui.legacyRow
import com.fieldrepository.app.questionnaire.ui.otherTakeOf
import com.fieldrepository.app.questionnaire.ui.partTwoOrder
import com.fieldrepository.app.questionnaire.ui.toFileRow
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

@QFeature("B25")
class InboxActionsTest {
    private fun obj(text: String) = Json.parseToJsonElement(text) as JsonObject

    @Test fun `the decide body carries the other take`() {
        val body = QuestionnairePortal.json.parseToJsonElement(QuestionnairePortal.json.encodeToString(QDecideRequest.serializer(), QDecideRequest("KEEP_THIS", "r2"))).jsonObject
        assertEquals("r2", body["otherRecordingId"]!!.jsonPrimitive.content)
    }

    @Test fun `File it preselects the candidate and sends session, target and who answered`() {
        val row = toFileRow(obj("""{"mediaId":"m1","name":"f.webm","date":"2026-06-23T05:00:00Z","sessionId":null,"candidate":{"sessionId":"s9","targetKey":"Q:lin3"}}"""))
        assertEquals("m1", row.mediaId)
        assertEquals("s9", row.candidateSessionId)
        assertEquals("Q:lin3", row.candidateTargetKey)
        val body = QuestionnairePortal.json.parseToJsonElement(
            QuestionnairePortal.json.encodeToString(QFileMediaRequest.serializer(), QFileMediaRequest("s9", listOf(QTargetRef(questionLineageId = "lin3")), listOf(QSubjectPatch("a1", "ANSWERED"))))
        ).jsonObject
        assertEquals(setOf("sessionId", "targets", "subjects"), body.keys)
        val everyone = QuestionnairePortal.json.parseToJsonElement(QuestionnairePortal.json.encodeToString(QFileMediaRequest.serializer(), QFileMediaRequest("s9"))).jsonObject
        assertEquals("subjects left to the server when everyone there answered", setOf("sessionId", "targets"), everyone.keys)
    }

    @Test fun `Not needed is kept on the server, so every device agrees`() {
        val method = com.fieldrepository.app.questionnaire.data.QuestionnaireApi::class.java.methods.single { it.name == "mediaNotNeeded" }
        assertEquals("questionnaire/media/{id}/not-needed", method.getAnnotation(retrofit2.http.POST::class.java)!!.value)
        val file = com.fieldrepository.app.questionnaire.data.QuestionnaireApi::class.java.methods.single { it.name == "fileMedia" }
        assertEquals("questionnaire/media/{id}/file", file.getAnnotation(retrofit2.http.POST::class.java)!!.value)
    }
}

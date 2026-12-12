package com.fieldrepository.app.data

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class OutboxFixTest {
    private val artisanBody =
        """{"name":"Ramesh Chhipa","aadhaarNumber":"234123412346","experienceYears":12,"craftId":"c1","place":"Bagru","notes":null}"""

    private fun refused(
        fields: List<String> = listOf("aadhaarNumber"),
        kind: String = OutboxKind.CREATE,
        createdId: String? = null,
    ) = PendingEntry(
        id = "e1",
        type = "artisan",
        payloadJson = artisanBody,
        label = "Ramesh Chhipa",
        createdAt = "2026-10-17T09:00:00Z",
        kind = kind,
        createdId = createdId,
        failure = "That Aadhaar number fails its checksum.",
        failureFields = fields,
    )

    @Test
    fun `a 422 names its fields by loc, without the leading body`() {
        val detail = Json.parseToJsonElement(
            """[{"loc":["body","aadhaarNumber"],"msg":"Value error, bad"},{"loc":["body","answers",3,"answerText"],"msg":"x"},{"loc":["body"],"msg":"whole"}]"""
        )
        assertEquals(listOf("aadhaarNumber", "answers.3.answerText"), refusalFieldPaths(detail))
    }

    @Test
    fun `an identity clash names its field`() {
        val detail = Json.parseToJsonElement("""{"code":"artisan_identity_conflict","field":"aadhaarNumber","message":"m"}""")
        assertEquals(listOf("aadhaarNumber"), refusalFieldPaths(detail))
        assertEquals(emptyList<String>(), refusalFieldPaths(JsonPrimitive("plain")))
    }

    @Test
    fun `an edit is written back as the field's own type and nothing else in the body moves`() {
        val fields = editablePayloadFields(artisanBody, listOf("aadhaarNumber"))
        val fixed = Json.parseToJsonElement(
            applyPayloadEdits(artisanBody, fields, mapOf("aadhaarNumber" to "499118665246", "experienceYears" to "14"))
        ).jsonObject
        assertEquals("499118665246", fixed["aadhaarNumber"]!!.jsonPrimitive.content)
        assertTrue(fixed["aadhaarNumber"]!!.jsonPrimitive.isString)
        assertEquals("14", fixed["experienceYears"]!!.jsonPrimitive.content)
        assertFalse(fixed["experienceYears"]!!.jsonPrimitive.isString)
        assertEquals("c1", fixed["craftId"]!!.jsonPrimitive.content)
        assertEquals("Bagru", fixed["place"]!!.jsonPrimitive.content)
    }

    @Test
    fun `only a body that never reached the server is offered for fixing`() {
        assertTrue(refused().isFixable())
        assertFalse("the record is saved; only files are left", refused(createdId = "r1").isFixable())
        assertFalse(refused(kind = OutboxKind.ATTACH).isFixable())
        assertFalse(refused().copy(failure = null).isFixable())
    }
}

package com.fieldrepository.app.data

import okhttp3.MediaType.Companion.toMediaTypeOrNull
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Test
import retrofit2.HttpException
import retrofit2.Response

class RefusalSentenceTest {

    private fun http(code: Int, body: String, type: String = "application/json"): HttpException = HttpException(
        Response.error<Any>(code, body.toResponseBody(type.toMediaTypeOrNull()))
    )

    private val oldPydanticCraftName =
        """{"detail":[{"type":"string_too_short","loc":["body","craftName"],"msg":"String should have at least 1 character","input":"","ctx":{"min_length":1}}]}"""

    private val newValidationShape =
        """{"detail":[{"type":"string_too_short","loc":["body","craftName"],"field":"craftName","label":"Craft name","msg":"Craft name can't be empty."}],""" +
            """"message":"Craft name can't be empty.","code":"validation_failed"}"""

    @Test
    fun `an old server's pydantic list names the field it refused`() {
        val failure = http(422, oldPydanticCraftName).apiFailure("Unable to save tool")
        assertEquals("Craft name: String should have at least 1 character.", failure.message)
        assertEquals(listOf("craftName"), failure.fields)
    }

    @Test
    fun `a new server's validation sentence is shown as written`() {
        val failure = http(422, newValidationShape).apiFailure("Unable to save tool")
        assertEquals("Craft name can't be empty.", failure.message)
        assertEquals(listOf("craftName"), failure.fields)
        assertEquals("Craft name can't be empty.", http(422, newValidationShape).userMessage("Unable to save tool"))
    }

    @Test
    fun `a string detail and an object detail still read as before`() {
        assertEquals("Record not found here", http(404, """{"detail":"Record not found here"}""").userMessage("x"))
        assertEquals(
            "Giriraj Prasad already holds that Aadhaar",
            http(409, """{"detail":{"code":"artisan_identity_conflict","message":"Giriraj Prasad already holds that Aadhaar"}}""")
                .userMessage("x"),
        )
        assertEquals(
            "artisan_identity_conflict",
            http(409, """{"detail":{"code":"artisan_identity_conflict","message":"m"}}""").apiFailure("x").code,
        )
    }

    @Test
    fun `the outbox tray shows the same sentence as the form`() {
        val refusal = http(422, oldPydanticCraftName).outboxRefusal("The server rejected this record.")
        assertEquals("Craft name: String should have at least 1 character.", refusal.reason)
        assertEquals(listOf("craftName"), refusal.fields)
        val empty = http(413, "").outboxRefusal("The server rejected this record.")
        assertEquals(TOO_LARGE_SENTENCE, empty.reason)
    }
}

package com.fieldrepository.app.data

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.doubleOrNull
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class RecordCompletenessTest {

    private fun shared(): File {
        var dir: File? = File("").absoluteFile
        while (dir != null) {
            val candidate = File(dir, "shared/record-completeness.json")
            if (candidate.isFile) return candidate
            dir = dir.parentFile
        }
        error("shared/record-completeness.json was not found above ${File("").absolutePath}")
    }

    private fun asset(): File = File(checkNotNull(shared().absoluteFile.parentFile?.parentFile), "android/app/src/main/assets/record-completeness.json")

    private fun rules(): CompletenessRules = checkNotNull(RecordCompletenessStore.decode(shared().readText()))

    private fun primitive(value: kotlinx.serialization.json.JsonElement): Any? = when {
        value is JsonNull -> null
        value is JsonPrimitive && value.isString -> value.content
        value is JsonPrimitive -> value.booleanOrNull ?: value.doubleOrNull
        else -> value.toString()
    }

    @Test
    fun `the shared vectors hold`() {
        val vectors = Json.parseToJsonElement(shared().readText()).jsonObject["vectors"]!!.jsonArray
        assertTrue("a vector table that failed to load would pass vacuously", vectors.isNotEmpty())
        val table = rules()
        for (element in vectors) {
            val vector = element.jsonObject
            val record = vector["record"]!!.jsonObject.mapValues { (_, v) -> primitive(v) }
            val counts = vector["counts"]!!.jsonObject.mapValues { (_, v) -> v.jsonPrimitive.int }
            val expect = vector["expect"]!!.jsonObject
            val block = evaluateCompleteness(table, vector["kind"]!!.jsonPrimitive.content, record, counts)
            assertEquals(vector.toString(), expect["filled"]!!.jsonPrimitive.int, block.filled)
            assertEquals(vector.toString(), expect["total"]!!.jsonPrimitive.int, block.total)
            assertEquals(vector.toString(), expect["missing"]!!.jsonArray.map { it.jsonPrimitive.content }, block.missing.map { it.key })
            assertEquals(vector.toString(), expect["requiredMissing"]!!.jsonPrimitive.int, block.requiredMissing)
            assertEquals(vector.toString(), expect["sentence"]!!.jsonPrimitive.content, completenessSentence(block))
        }
    }

    @Test
    fun `the bundled asset is the shared file, byte for byte`() {
        val normalise = { f: File -> f.readText().replace("\r\n", "\n").toByteArray() }
        assertArrayEquals(normalise(shared()), normalise(asset()))
    }

    @Test
    fun `a record's block decodes from the API and old payloads without one still decode`() {
        val json = Json { ignoreUnknownKeys = true }
        val withBlock = json.decodeFromString(ArtisanDetailDto.serializer(),
            """{"id":"a","name":"N","completeness":{"rulesVersion":1,"filled":5,"total":7,"percent":71,"requiredMissing":1,
               "missing":[{"key":"dateOfBirth","label":"Date of birth","words":"date of birth","level":"required"}]}}""")
        assertEquals(71, withBlock.completeness!!.percent)
        assertTrue(withBlock.completeness.missing.single().required)
        val without = json.decodeFromString(ArtisanDetailDto.serializer(), """{"id":"a","name":"N"}""")
        assertNull(without.completeness)
        assertEquals(CompletenessFilter.REQUIRED, CompletenessFilter.parse("REQUIRED"))
        assertEquals(CompletenessFilter.ALL, CompletenessFilter.parse("junk"))
        assertEquals("QUESTIONNAIRE".let(CompletenessKind::forMode), CompletenessKind.INTERVIEW)
        assertNull(CompletenessKind.forMode("PROCESS"))
    }
}

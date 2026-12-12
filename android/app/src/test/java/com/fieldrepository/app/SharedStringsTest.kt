package com.fieldrepository.app

import com.fieldrepository.app.questionnaire.QFeature
import com.fieldrepository.app.questionnaire.data.QuestionnaireCopy
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Test
import java.io.File

class SharedStringsTest {
    private fun repoFile(path: String): File =
        generateSequence(File(".").absoluteFile) { it.parentFile }.map { File(it, path) }.firstOrNull { it.isFile }
            ?: error("$path not found above ${File(".").absolutePath}")

    private val table: Map<String, String> by lazy {
        val root = Json.parseToJsonElement(repoFile("shared/strings/questionnaire.json").readText()) as JsonObject
        (root["strings"] as JsonObject).mapValues { it.value.jsonPrimitive.content }
    }

    @QFeature("B37")
    @Test
    fun `every shared sentence the app holds is the table's, character for character`() {
        val differ = QuestionnaireCopy.shared.filter { (key, text) -> table[key] != text }
            .mapValues { (key, text) -> "app: $text | table: ${table[key]}" }
        assertEquals("sentences that differ from shared/strings/questionnaire.json", emptyMap<String, String>(), differ)
    }
}

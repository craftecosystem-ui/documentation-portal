package com.fieldrepository.app.ui.trace

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class TraceParamsTest {

    private val spec: JsonObject by lazy {
        val file = File("../../trace-engine/spec.json")
        assertTrue(
            "expected the shared spec at ${file.absolutePath}. If the tree moved, fix the path rather " +
                "than delete the assertion.",
            file.exists(),
        )
        Json.parseToJsonElement(file.readText(Charsets.UTF_8)).jsonObject
    }

    private val specFields: List<JsonObject> by lazy {
        spec.getValue("fields").jsonArray.map { it.jsonObject }
    }

    private val surfaced: List<JsonObject> by lazy {
        specFields.filter { it.text("control") != "none" }
    }

    private fun JsonObject.text(name: String): String? = this[name]?.jsonPrimitive?.contentOrNull

    @Test
    fun theHandsetDrawsEverySettingTheSpecSurfacesAndNothingElse() {
        val keys = TRACE_CONTROLS.map { it.key }
        assertEquals("A control appears under two rows", keys.size, keys.toSet().size)
        assertEquals(
            "Every setting the spec surfaces is on the phone, and nothing else is",
            surfaced.map { it.text("key")!! }.toSet(),
            keys.toSet(),
        )
        assertEquals(surfaced.size, TRACE_PARAM_COUNT)
        assertEquals(1, TRACE_NUMBER_CHOICES.size)
        specFields
            .filter { it.text("control") == "none" }
            .forEach { assertTrue(it.text("hiddenReason").orEmpty().length > 20) }
    }
}

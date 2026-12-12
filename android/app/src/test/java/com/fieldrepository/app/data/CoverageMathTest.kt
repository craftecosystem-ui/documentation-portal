package com.fieldrepository.app.data

import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Test

class CoverageMathTest {
    private val json = Json { ignoreUnknownKeys = true }

    private fun fixture(): JsonObject {
        val text = javaClass.classLoader!!.getResource("coverage-parity.json")!!.readText()
        return json.parseToJsonElement(text).jsonObject
    }

    private fun ints(array: JsonArray): List<Int> = array.map { it.jsonPrimitive.int }

    @Test
    fun breaksAndBinsMatchTheSharedFixture() {
        val rows = fixture()["quantile"]!!.jsonArray
        check(rows.isNotEmpty())
        for (row in rows) {
            val case = row.jsonObject
            val name = case["name"]!!.jsonPrimitive.content
            val values = ints(case["values"]!!.jsonArray)
            val breaks = quantileBreaks(values)
            assertEquals(name, ints(case["breaks"]!!.jsonArray), breaks)
            assertEquals(name, ints(case["bins"]!!.jsonArray), values.map { binOf(it, breaks) })
        }
    }

    @Test
    fun fillsMatchTheSharedFixture() {
        val rows = fixture()["fills"]!!.jsonArray
        check(rows.isNotEmpty())
        for (row in rows) {
            val case = row.jsonObject
            val name = case["name"]!!.jsonPrimitive.content
            val units = json.decodeFromJsonElement(ListSerializer(CoverageUnit.serializer()), case["units"]!!)
            val shapes = case["shapes"]!!.jsonArray.map {
                CoverageShapeKey(it.jsonObject["lgd"]!!.jsonPrimitive.int, it.jsonObject["stateLgd"]!!.jsonPrimitive.int)
            }
            val got = fillsFor(
                units,
                case["level"]!!.jsonPrimitive.content,
                case["metric"]!!.jsonPrimitive.content,
                shapes
            ).toSortedMap()
            val want = case["fills"]!!.jsonArray.associate {
                val o = it.jsonObject
                o["lgd"]!!.jsonPrimitive.int to CoverageFill(
                    o["value"]!!.jsonPrimitive.int,
                    o["hostsChild"]!!.jsonPrimitive.boolean
                )
            }.toSortedMap()
            assertEquals(name, want, got)
        }
    }
}

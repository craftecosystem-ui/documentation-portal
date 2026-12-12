package com.fieldrepository.app.data

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.double
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Test

class PlaceSearchParityTest {

    private val json = Json { ignoreUnknownKeys = true; isLenient = true }

    private val table: JsonObject by lazy {
        val stream = javaClass.classLoader!!.getResourceAsStream("placeSearchParity.json")
            ?: error("placeSearchParity.json is missing from app/src/test/resources")
        json.parseToJsonElement(stream.bufferedReader().use { it.readText() }).jsonObject
    }

    private fun JsonObject.str(key: String): String? =
        (this[key] as? JsonPrimitive)?.takeIf { it.isString }?.content

    @Test
    fun `every request URL is byte-identical to the web's`() {
        val key = table.str("key")!!
        val mismatches = mutableListOf<String>()
        for (element in table["parse"]!!.jsonArray) {
            val case = element.jsonObject
            val proximity = (case["proximity"] as? JsonObject)?.let {
                it["lon"]!!.jsonPrimitive.double to it["lat"]!!.jsonPrimitive.double
            }
            val actual = placeSearchUrl(case.str("query")!!, key, proximity)
            val expected = case.str("expectedUrl")!!
            if (actual != expected) mismatches += "${case.str("name")}\n  web: $expected\n  kot: $actual"
        }
        assertEquals("URL parity diff:\n" + mismatches.joinToString("\n"), 0, mismatches.size)
    }

    @Test
    fun `every parsed result matches the web's, hit for hit`() {
        val mismatches = mutableListOf<String>()
        for (element in table["parse"]!!.jsonArray) {
            val case = element.jsonObject
            val name = case.str("name")!!
            val status = case["status"]!!.jsonPrimitive.int
            val notJson = case["notJson"]!!.jsonPrimitive.boolean
            val body = case.str("body")!!

            if (status != 200) {
                val expected = case["expectedError"]!!.jsonObject
                val failure = placeSearchStatusFailure(status)
                if (failure.status != expected["status"]!!.jsonPrimitive.int) {
                    mismatches += "$name: status ${failure.status} vs ${expected["status"]}"
                }
                if (failure.message != expected.str("message")) {
                    mismatches += "$name: message '${failure.message}' vs '${expected.str("message")}'"
                }
                continue
            }

            if (notJson) {
                val thrown = runCatching { parsePlaceSearchResponse(body) }.exceptionOrNull()
                val expected = case["expectedError"]!!.jsonObject
                val failure = thrown as? PlaceSearchException
                if (failure == null) {
                    mismatches += "$name: expected a PlaceSearchException, got $thrown"
                } else {
                    if (failure.status != expected["status"]!!.jsonPrimitive.int) {
                        mismatches += "$name: status ${failure.status} vs ${expected["status"]}"
                    }
                    if (failure.message != expected.str("message")) {
                        mismatches += "$name: message '${failure.message}' vs '${expected.str("message")}'"
                    }
                }
                continue
            }

            val actual = parsePlaceSearchResponse(body)
            val expected = case["expectedHits"]!!.jsonArray
            if (actual.size != expected.size) {
                mismatches += "$name: ${actual.size} hits vs ${expected.size}"
                continue
            }
            expected.forEachIndexed { index, expectedElement ->
                val want = expectedElement.jsonObject
                val got = actual[index]
                val where = "$name[$index]"
                if (got.id != want.str("id")) mismatches += "$where id '${got.id}' vs '${want.str("id")}'"
                if (got.name != want.str("name")) mismatches += "$where name '${got.name}' vs '${want.str("name")}'"
                if (got.context != want.str("context")) {
                    mismatches += "$where context '${got.context}' vs '${want.str("context")}'"
                }
                if (got.lon != want["lon"]!!.jsonPrimitive.double) {
                    mismatches += "$where lon ${got.lon} vs ${want["lon"]}"
                }
                if (got.lat != want["lat"]!!.jsonPrimitive.double) {
                    mismatches += "$where lat ${got.lat} vs ${want["lat"]}"
                }
                val wantBox = want["bbox"] as? JsonArray
                val gotBox = got.bounds
                when {
                    wantBox == null && gotBox != null -> mismatches += "$where bbox $gotBox vs none"
                    wantBox != null && gotBox == null -> mismatches += "$where bbox none vs $wantBox"
                    wantBox != null && gotBox != null -> {
                        val want4 = wantBox.map { it.jsonPrimitive.double }
                        val got4 = listOf(gotBox.west, gotBox.south, gotBox.east, gotBox.north)
                        if (want4 != got4) mismatches += "$where bbox $got4 vs $want4"
                    }
                }
            }
        }
        assertEquals("Hit parity diff:\n" + mismatches.joinToString("\n"), 0, mismatches.size)
    }
}

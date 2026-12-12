package com.fieldrepository.app.ui

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class InheritedPlaceTest {

    private val ramesh = InheritedPlace(
        fromName = "Ramesh Chhipa",
        sourceId = "a1",
        state = "Rajasthan",
        district = "Jaipur",
        village = "Bagru"
    )

    @Test
    fun `a box somebody already answered is never replaced`() {
        val result = inheritStatedAddress("Gujarat", "", "Bhuj", ramesh)
        assertEquals("Gujarat", result.state)
        assertEquals("", result.district)
        assertEquals("Bhuj", result.village)
        assertTrue(result.filled.isEmpty())
    }

    @Test
    fun `both clients fill the boxes the shared contract names and write no provenance key`() {
        val contract = Json.parseToJsonElement(repoSource("shared/stated-address-prefill-contract.json", "../shared/stated-address-prefill-contract.json")).jsonObject
        assertEquals(listOf("state", "district", "village", "pincode"), contract["fields"]!!.jsonArray.map { it.jsonPrimitive.content })
        assertEquals(JsonNull, contract["provenanceMetadataKey"])
        for (vector in contract["vectors"]!!.jsonArray.map { it.jsonObject }) {
            fun JsonObject.text(key: String) = this[key]!!.jsonPrimitive.content
            val current = vector["current"]!!.jsonObject
            val artisan = vector["artisan"]!!.jsonObject
            val expect = vector["expect"]!!.jsonObject
            val result = inheritStatedAddress(
                current.text("state"), current.text("district"), current.text("village"),
                InheritedPlace("A", "a1", artisan.text("state"), artisan.text("district"), artisan.text("village"), artisan.text("pincode")),
                pincode = current.text("pincode")
            )
            val name = vector.text("name")
            assertEquals(name, expect.text("state"), result.state)
            assertEquals(name, expect.text("district"), result.district)
            assertEquals(name, expect.text("village"), result.village)
            assertEquals(name, expect.text("pincode"), result.pincode)
        }
        val source = repoSource(
            "android/app/src/main/java/com/fieldrepository/app/ui/LocationFields.kt",
            "src/main/java/com/fieldrepository/app/ui/LocationFields.kt",
        )
        assertFalse("the web writes no statedFrom, so Android must not either", source.contains("\"statedFrom\""))
    }
}

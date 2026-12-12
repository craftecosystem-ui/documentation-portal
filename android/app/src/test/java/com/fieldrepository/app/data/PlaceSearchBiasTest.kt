package com.fieldrepository.app.data

import org.junit.Assert.assertEquals
import org.junit.Test

class PlaceSearchBiasTest {

    private val odisha = 83.6 to 21.3

    @Test
    fun `a dropped bias leaves no proximity parameter in the URL`() {
        val url = placeSearchUrl("Barpali", "TESTKEY", placeSearchBias(Double.NaN to 21.3))
        assertEquals(
            "https://api.maptiler.com/geocoding/Barpali.json" +
                "?key=TESTKEY&country=in&language=en&limit=8&autocomplete=true",
            url
        )

        val biased = placeSearchUrl("Barpali", "TESTKEY", placeSearchBias(odisha))
        assertEquals(
            "https://api.maptiler.com/geocoding/Barpali.json" +
                "?key=TESTKEY&country=in&language=en&limit=8&autocomplete=true&proximity=83.6%2C21.3",
            biased
        )
    }
}

package com.fieldrepository.app.ui.trace

import org.junit.Assert.assertEquals
import org.junit.Test

class TraceWireTest {

    @Test
    fun theRgbaMarshallingIsAnExactRoundTrip() {
        val pixels = intArrayOf(
            0xFF102030.toInt(),
            0x80FFFFFF.toInt(),
            0x00000000,
            0xFFFF0000.toInt(),
            0xFF00FF00.toInt(),
            0xFF0000FF.toInt(),
        )
        val bytes = ByteArray(pixels.size * 4)
        traceArgbRowToRgba(pixels, pixels.size, bytes, 0)

        val image = traceImageOf(bytes, pixels.size, 1)
        assertEquals(pixels.size, image.width)
        assertEquals(1, image.height)
        pixels.indices.forEach { i ->
            assertEquals(
                "Channel order drifted at pixel $i — see traceArgbRowToRgba's docblock.",
                pixels[i],
                image.pixels[i],
            )
        }
    }
}

package com.offlinetracer.imaging

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class MatteTest {

    private fun opaque(r: Int, g: Int, b: Int): Int = RgbaImage.argb(255, r, g, b)

    @Test
    fun borderFloodDoesNotOverflowOnALargeImage() {
        val big = RgbaImage(600, 600).fill(opaque(200, 200, 200))
        for (y in 250..350) for (x in 250..350) big[x, y] = opaque(10, 200, 10)
        val alpha = Matte.borderFlood(big, 0.1f, feather = 0f)
        assertEquals(0f, alpha[0, 0], 1e-5f)
        assertEquals(1f, alpha[300, 300], 1e-5f)
    }
}

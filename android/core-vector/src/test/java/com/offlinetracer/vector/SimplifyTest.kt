package com.offlinetracer.vector

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class SimplifyTest {

    @Test
    fun worstCaseSplitDepthDoesNotOverflowTheStack() {
        val n = 5000
        val pts = ArrayList<VecPoint>(n)
        for (i in 0 until n) pts.add(VecPoint(i.toFloat(), if (i % 2 == 0) 0f else 2f))
        val out = Simplify.douglasPeucker(pts, 0.5f)
        assertEquals(n, out.size, "every sawtooth vertex deviates by 2 px and must survive")
    }
}

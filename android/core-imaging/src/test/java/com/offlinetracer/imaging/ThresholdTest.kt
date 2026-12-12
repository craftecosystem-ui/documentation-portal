package com.offlinetracer.imaging

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class ThresholdTest {

    @Test
    fun hysteresisFloodsALongChainWithoutOverflowingTheStack() {
        val n = 512
        val src = GrayF(n, n).fill(0.5f)
        src[0, 0] = 1f
        val m = Threshold.hysteresis(src, 0.3f, 0.9f)
        assertEquals(n * n, m.countTrue())
    }
}

package com.offlinetracer.pipeline

import com.offlinetracer.imaging.GrayF
import com.offlinetracer.imaging.Mask
import com.offlinetracer.imaging.RgbaImage
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.sqrt
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ResourcesTest {

    @Test
    fun anImageBombIsRefusedWithASentenceThatSaysWhatToDo() {
        assertNull(Resources.decodeRefusal(4000, 3000))
        val side = ceil(sqrt(ResourceSpec.MAX_SOURCE_PIXELS.toDouble())).toInt() + 1
        val refusal = Resources.decodeRefusal(side, side)
        assertEquals(
            ResourceSpec.TOO_LARGE.replace("{width}", "$side").replace("{height}", "$side")
                .replace("{edge}", "${ResourceSpec.SUGGESTED_LONG_EDGE}"),
            refusal,
        )
        assertTrue(refusal!!.contains("${ResourceSpec.SUGGESTED_LONG_EDGE} px on the long side"))
        assertNotNull(Resources.decodeRefusal((ResourceSpec.MAX_SOURCE_EDGE + 1).toInt(), 10))
    }
}

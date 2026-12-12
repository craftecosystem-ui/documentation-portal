package com.offlinetracer.pipeline

import com.offlinetracer.imaging.Color
import com.offlinetracer.imaging.Noise
import com.offlinetracer.imaging.NoiseSpec
import com.offlinetracer.imaging.RgbaImage
import com.offlinetracer.imaging.Xorshift32
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertSame
import kotlin.test.assertTrue

class CleanPhotoTest {

    private fun grey(w: Int, h: Int, sigma: Double): RgbaImage {
        val rng = Xorshift32(0x9E3779B9.toInt())
        val px = IntArray(w * h)
        for (y in 0 until h) {
            for (x in 0 until w) {
                val base = 96 + (x * 64.0) / w + (if (y % 40 < 20) 0 else 40)
                val u = max(rng.next(), 1e-12)
                val v = rng.next()
                val g = sqrt(-2 * ln(u)) * cos(2 * Math.PI * v)
                val c = min(255L, max(0L, Math.round(base + sigma * g))).toInt()
                px[y * w + x] = (0xFF shl 24) or (c shl 16) or (c shl 8) or c
            }
        }
        return RgbaImage(w, h, px)
    }

    @Test
    fun cleanPhotoLowersTheNoiseInBandsAndReportsTheSameJsonAsTheWeb() {
        val noisy = grey(80, 600, 10.0)
        val result = Pipeline.cleanPhoto(noisy)
        val report = result.report
        assertEquals("CLEAN_PHOTO", report.method)
        assertEquals(NoiseSpec.ENGINE_VERSION, report.engineVersion)
        assertEquals(Noise.PLAN_ANISOTROPIC, report.params.appliedMode)
        assertTrue(report.sigmaYAfter < report.sigmaYBefore / 2)
        val plan = Noise.plan("AUTO", 1f, report.sigmaYBefore, 1)
        val original = Color.toGray(noisy)
        val whole = Noise.apply(original, plan)
        for (i in intArrayOf(0, 80 * 255 + 7, 80 * 256 + 40, 80 * 599 + 79)) {
            val delta = (whole.data[i].toDouble() - original.data[i].toDouble()) * 255
            val expected = min(255L, max(0L, Math.round((noisy.pixels[i] and 0xFF) + delta))).toInt()
            assertEquals(expected, result.image.pixels[i] and 0xFF, "pixel $i")
        }
        val keys = Json.parseToJsonElement(Json.encodeToString(CleanPhotoReport.serializer(), report)).jsonObject.keys.toList()
        assertEquals(
            listOf(
                "method", "engineVersion", "params", "sigmaY_before", "sigmaY_after", "sigmaCb", "sigmaCr",
                "blockiness", "deblocked", "flattened", "width", "height",
            ),
            keys,
        )
        val clean = grey(64, 48, 0.0)
        val untouched = CleanPhoto.run(clean, CleanPhotoOptions(deblock = false))
        assertEquals(Noise.PLAN_NONE, untouched.report.params.appliedMode)
        assertSame(clean, untouched.image)
    }
}

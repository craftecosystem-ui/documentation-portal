package com.offlinetracer.vector

import com.offlinetracer.imaging.GrayF
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class RasterTest {

    private fun rect(x0: Float, y0: Float, x1: Float, y1: Float): VecPath =
        VecPath(
            VecPoint(x0, y0),
            listOf(
                VecSeg.Line(VecPoint(x1, y0)),
                VecSeg.Line(VecPoint(x1, y1)),
                VecSeg.Line(VecPoint(x0, y1)),
            ),
            closed = true,
        )

    private fun coverage(g: GrayF): Float {
        var s = 0f
        for (v in g.data) s += v
        return s
    }

    @Test
    fun evenOddAndNonZeroDifferOnNestedSameWindingRings() {
        val outer = rect(2f, 2f, 8f, 8f)
        val inner = rect(4f, 4f, 6f, 6f)
        val nonZero = coverage(Raster.fill(listOf(outer, inner), 10, 10, FillRule.NONZERO))
        val evenOdd = coverage(Raster.fill(listOf(outer, inner), 10, 10, FillRule.EVENODD))
        assertEquals(36f, nonZero, 0.4f)
        assertEquals(32f, evenOdd, 0.4f)
    }

    @Test
    fun strokeOutlineHasTheAreaOfItsRectangle() {
        val line = VecPath(VecPoint(1f, 5f), listOf(VecSeg.Line(VecPoint(9f, 5f))))
        val outline = StrokeStyle.outlineStroke(line, 2f, LineCap.BUTT, LineJoin.MITER)
        val g = Raster.fill(listOf(outline), 10, 10, FillRule.NONZERO)
        assertEquals(16f, coverage(g), 0.5f)
    }

    @Test
    fun renderCompositesOverTheBackground() {
        val shape = VecShape(rect(2f, 2f, 8f, 8f), VecStyle(stroke = null, fill = 0xFF000000.toInt()))
        val d = VecDocument(10f, 10f, listOf(VecLayer("l", "L", listOf(shape))))
        val img = Raster.render(d, 10, 10, 0xFFFFFFFF.toInt())
        assertEquals(0xFF000000.toInt(), img[5, 5])
        assertEquals(0xFFFFFFFF.toInt(), img[0, 0])
    }
}

package com.fieldrepository.app.ui.trace

import com.offlinetracer.pipeline.ResourceSpec
import com.offlinetracer.imaging.RgbaImage
import com.offlinetracer.pipeline.EdgeEngine
import com.offlinetracer.pipeline.TraceParams
import com.offlinetracer.vector.VecDocument
import com.offlinetracer.vector.VecLayer
import com.offlinetracer.vector.VecPath
import com.offlinetracer.vector.VecPoint
import com.offlinetracer.vector.VecSeg
import com.offlinetracer.vector.VecShape
import com.offlinetracer.vector.VecStyle
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TraceRuntimeTest {

    @Test
    fun theReserveIsHeldBackForTheRestOfTheApp() {
        val pixels = 1600L * 1200L
        val exact = tracePeakBytes(pixels, pixels, EdgeEngine.FDOG)
        assertNotNull(traceMemoryRefusal(pixels, pixels, EdgeEngine.FDOG, exact))
        assertNull(traceMemoryRefusal(pixels, pixels, EdgeEngine.FDOG, exact + ResourceSpec.ANDROID_RESERVE_BYTES))
    }

    @Test
    fun aRealTraceProducesGeometryAnSvgAndTheStagesThatRan() = runBlocking {
        val width = 64
        val height = 64
        val pixels = IntArray(width * height) { index ->
            val y = index / width
            if (y in 28..35) 0xFF000000.toInt() else 0xFFFFFFFF.toInt()
        }
        val decoded = traceRunEngine(
            src = RgbaImage(width, height, pixels),
            params = TraceParams().sanitized(),
            preview = false,
            onProgress = {},
        )

        assertEquals(width, decoded.width)
        assertEquals(height, decoded.height)
        assertTrue("A black bar on white must produce at least one path", decoded.shapeCount > 0)
        assertTrue(decoded.svg.startsWith("<?xml"))
        assertEquals(decoded.shapeCount, decoded.geometry.shapeCount)
        decoded.geometry.validate()
        assertEquals(
            "Every stage the engine ran must be reported, or the weights cannot be measured",
            com.offlinetracer.pipeline.Stages.ALL.size,
            decoded.stages.size,
        )
        assertEquals("This engine's classifier cannot fill this field", "", decoded.suggestedStyleId)
    }

    @Test
    fun theGeometryRoundTripsBackIntoADocument() {
        val original = VecDocument(
            width = 200f,
            height = 100f,
            layers = listOf(
                VecLayer(
                    id = "trace",
                    name = TRACE_LAYER_NAME,
                    shapes = listOf(
                        VecShape(
                            VecPath(
                                VecPoint(1f, 2f),
                                listOf(
                                    VecSeg.Line(VecPoint(3f, 4f)),
                                    VecSeg.Quad(VecPoint(5f, 6f), VecPoint(7f, 8f)),
                                    VecSeg.Cubic(VecPoint(9f, 10f), VecPoint(11f, 12f), VecPoint(13f, 14f)),
                                ),
                                closed = true,
                            ),
                            VecStyle(),
                        )
                    ),
                )
            ),
        )
        val geometry = traceGeometryOf(original)
        geometry.validate()
        val back = traceDocumentOf(geometry, 200, 100, background = null).document

        assertEquals(original.shapeCount(), back.shapeCount())
        assertEquals(original.nodeCount(), back.nodeCount())
        assertEquals(
            original.layers[0].shapes[0].path.segments,
            back.layers[0].shapes[0].path.segments,
        )
        assertEquals(VecPoint(1f, 2f), back.layers[0].shapes[0].path.start)
        assertTrue(back.layers[0].shapes[0].path.closed)
    }
}

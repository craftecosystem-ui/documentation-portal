package com.offlinetracer.pipeline

import com.offlinetracer.imaging.RgbaImage
import kotlin.math.abs
import kotlin.math.max
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class PipelineTest {

    private val white = RgbaImage.argb(255, 255, 255, 255)
    private val black = RgbaImage.argb(255, 0, 0, 0)

    private fun blank(size: Int): RgbaImage = RgbaImage(size, size).fill(white)

    private fun cross(size: Int, thickness: Int): RgbaImage {
        val img = blank(size)
        val lo = (size - thickness) / 2
        val hi = lo + thickness
        for (y in 0 until size) for (x in lo until hi) img[x, y] = black
        for (x in 0 until size) for (y in lo until hi) img[x, y] = black
        return img
    }

    @Test
    fun theDocumentIsInSourceCoordinatesAndNotInWorkingCoordinates() {
        val src = cross(768, 72)
        val result = Pipeline.run(
            src,
            TraceParams(preprocess = PreprocessParams(workingLongEdge = 256)),
            classify = false,
        )
        assertEquals(256, result.workingWidth, "the trace should have run at the working size")
        assertEquals(768, result.sourceWidth)
        assertEquals(768f, result.document.width, "the canvas must be the source frame")
        assertEquals(768f, result.document.height)
        assertTrue(result.document.shapeCount() > 0, "no geometry; notes were ${result.notes}")

        val bounds = result.document.bounds()
        assertTrue(bounds[2] > 512f, "maxX ${bounds[2]} is still in working coordinates")
        assertTrue(bounds[3] > 512f, "maxY ${bounds[3]} is still in working coordinates")
        assertTrue(bounds[2] <= 769f, "maxX ${bounds[2]} escaped the frame")
        assertTrue(bounds[3] <= 769f, "maxY ${bounds[3]} escaped the frame")
        assertTrue(
            result.notes.any { it.contains("scaled back to") },
            "the downscale must be explained: ${result.notes}",
        )
    }

    @Test
    fun cancellingPartWayThroughStopsEveryLaterStage() {
        val token = CancellationToken()
        val seen = ArrayList<String>()
        val listener = ProgressListener { id, _, _ ->
            if (seen.isEmpty() || seen[seen.size - 1] != id) seen.add(id)
            if (id == Stages.DENOISE) token.cancel()
        }
        assertFailsWith<CancelledException> {
            Pipeline.run(cross(128, 12), TraceParams(), listener, token)
        }
        assertTrue(seen.contains(Stages.DENOISE), "the cancel point was never reached: $seen")
        assertTrue(!seen.contains(Stages.CONTRAST), "a stage after the cancel still ran: $seen")
        assertTrue(!seen.contains(Stages.VECTORISE), "a stage after the cancel still ran: $seen")
    }
}

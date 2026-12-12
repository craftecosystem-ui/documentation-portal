package com.offlinetracer.pipeline

import com.offlinetracer.imaging.EdgeModel
import com.offlinetracer.imaging.EdgeModelRegistry
import com.offlinetracer.imaging.GrayF
import com.offlinetracer.imaging.NoEdgeModel
import com.offlinetracer.imaging.RgbaImage
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

class EdgeModelTest {

    private class FakeModel(
        override val id: String,
        override val displayName: String = id,
        override val isAvailable: Boolean = true,
        private val behaviour: (GrayF) -> GrayF = { src ->
            val out = FloatArray(src.size)
            for (i in out.indices) out[i] = 1f - src.data[i]
            GrayF(src.width, src.height, out)
        },
    ) : EdgeModel {
        var calls = 0
            private set

        override fun infer(src: GrayF): GrayF {
            calls++
            return behaviour(src)
        }
    }

    @BeforeTest
    fun clearBefore() = EdgeModelRegistry.clear()

    @AfterTest
    fun clearAfter() = EdgeModelRegistry.clear()

    @Test
    fun aModelThatThrowsIsNamedWithItsErrorAndDoesNotTakeTheTraceDown() {
        EdgeModelRegistry.register(
            FakeModel("crashy", displayName = "Crashy") {
                throw IllegalStateException("tensor rank 3 expected")
            }
        )

        val result = trace("crashy")

        val note = result.notes.firstOrNull { it.contains("Crashy") }
        assertTrue(note != null, "the failing model was not named: ${result.notes}")
        assertTrue(note.contains("failed while running"), note)
        assertTrue(
            note.contains("tensor rank 3 expected"),
            "the model's own message is the only clue the user has: $note",
        )
        assertTrue(result.document.shapeCount() > 0, "the trace must survive a model that throws")
    }

    private fun trace(modelId: String) = Pipeline.run(
        cross(96, 10),
        TraceParams(edge = EdgeParams(engine = EdgeEngine.MODEL, modelId = modelId)),
        classify = false,
    )

    private fun cross(size: Int, thickness: Int): RgbaImage {
        val img = RgbaImage(size, size).fill(0xFFFFFFFF.toInt())
        val mid = size / 2
        val half = thickness / 2
        for (y in 0 until size) for (x in mid - half until mid - half + thickness) img[x, y] = 0xFF000000.toInt()
        for (x in 0 until size) for (y in mid - half until mid - half + thickness) img[x, y] = 0xFF000000.toInt()
        return img
    }
}

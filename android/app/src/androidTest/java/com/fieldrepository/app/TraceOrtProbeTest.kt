package com.fieldrepository.app

import android.util.Log
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.fieldrepository.app.data.IMAGE_MODEL_TEED
import com.offlinetracer.imaging.LearnedSpec
import com.offlinetracer.imaging.RgbaImage
import com.offlinetracer.models.LearnedEdges
import com.offlinetracer.pipeline.EdgeEngine
import com.offlinetracer.pipeline.Pipeline
import com.offlinetracer.pipeline.TraceParams
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class TraceOrtProbeTest {
    private val tag = "FRTRACEORT"

    private val assetPath = "trace-models/${IMAGE_MODEL_TEED.artifactId}/${IMAGE_MODEL_TEED.file.fileName}"

    private fun teedBytes(): ByteArray? = runCatching {
        InstrumentationRegistry.getInstrumentation().context.assets.open(assetPath).use { it.readBytes() }
    }.getOrNull()

    @Test
    fun theLearnedEdgesReachThePipeline() {
        val model = teedBytes()
        assumeTrue("$assetPath is not packed into the test APK", model != null)
        LearnedEdges.load(model!!)
        try {
            val width = 160
            val height = 120
            val src = RgbaImage(width, height, IntArray(width * height) { i ->
                if (((i % width) / 16 + (i / width) / 16) % 2 == 0) 0xffe6e6e6.toInt() else 0xff191919.toInt()
            })
            val base = TraceParams()
            val params = base.copy(edge = base.edge.copy(engine = EdgeEngine.MODEL, modelId = LearnedSpec.EDGE_MODEL_ID))
            assertTrue(LearnedEdges.prepare(LearnedEdges.wanted(params.edge)) {})
            val result = Pipeline.run(src, params, classify = false)
            Log.i(tag, "pipeline with learned edges: ${result.notes}")
            assertTrue(
                "the pipeline did not use the learned edges: ${result.notes}",
                result.notes.any { it.contains("Edges came from the \"${LearnedSpec.EDGE_LABEL}\" model") },
            )
        } finally {
            LearnedEdges.unload()
        }
    }
}

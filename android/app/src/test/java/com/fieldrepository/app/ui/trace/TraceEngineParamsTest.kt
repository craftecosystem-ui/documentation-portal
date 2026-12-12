package com.fieldrepository.app.ui.trace

import com.offlinetracer.pipeline.EdgeEngine
import com.offlinetracer.pipeline.TraceParams
import com.offlinetracer.pipeline.VectorModeParam
import org.junit.Assert.assertEquals
import org.junit.Test

class TraceEngineParamsTest {

    @Test
    fun aTreeSurvivesTheWireForm() {
        val original = TraceParams(
            edge = TraceParams().edge.copy(engine = EdgeEngine.CANNY, sensitivity = 0.73f),
            output = TraceParams().output.copy(vectorMode = VectorModeParam.OUTLINE),
            styleId = "woodcut",
        ).sanitized()
        val back = traceParamsOf(traceValuesOfParams(original))
        assertEquals(original, back)
    }

    @Test
    fun opaqueWhiteRoundTripsThroughTheSignedInt() {
        val white = traceApplyLeaves(
            TraceParams(),
            mapOf("output.background" to TraceValue.Num(TRACE_OPAQUE_WHITE)),
        )
        assertEquals(
            "4294967295 must wrap to -1, not saturate to Int.MAX_VALUE",
            0xFFFFFFFF.toInt(),
            white.output.background,
        )
        assertEquals(TRACE_OPAQUE_WHITE, traceValuesOfParams(white).number("output.background")!!, 0.5)
    }

    @Test
    fun aPortalWrittenTreeOpens() {
        val portal = """{"output":{"strokeColor":4278190080,"background":4294967295}}"""
        val params = traceParamsOfWire(portal)
        assertEquals(0xFF000000.toInt(), params.output.strokeColor)
        assertEquals(0xFFFFFFFF.toInt(), params.output.background)
    }

    @Test
    fun anUnknownKeyInAPatchIsIgnoredRatherThanThrown() {
        val after = traceApplyLeaves(TraceParams(), mapOf("preprocess.somethingNewer" to TraceValue.Num(1.0)))
        assertEquals(TraceParams().sanitized(), after)
    }
}

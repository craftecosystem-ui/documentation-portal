package com.offlinetracer.pipeline

import com.offlinetracer.imaging.Classify
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

class SubjectsTest {

    private fun measured(
        kind: Classify.SourceKind,
        confidence: Float,
        separable: Boolean = false,
        saturationSpread: Float = 0.3f,
    ) = Classify.SourceProfile(
        bimodality = 0.5f,
        edgeDensity = 0.1f,
        orientationEntropy = 0.8f,
        saturationSpread = saturationSpread,
        isLineArt = false,
        isHighTexture = false,
        isFlatGraphic = false,
        suggestion = "synthetic",
        separableSubject = separable,
        kind = kind,
        confidence = confidence,
    )

    private fun autoParams(
        mode: AutoMode = AutoMode.APPLY,
        subjectId: String = "",
        handTuned: Set<String> = emptySet(),
        allowMatte: Boolean = true,
    ) = AutoParams(mode = mode, subjectId = subjectId, handTuned = handTuned, allowMatte = allowMatte)

    @Test
    fun autoNeverOverwritesAHandTunedKnob() {
        val hand = setOf(Knobs.MIN_BLOB_AREA, Knobs.EDGE_SENSITIVITY)
        val tuned = Styles.default().params
            .copy(auto = autoParams(handTuned = hand))
            .copy(
                cleanup = Styles.default().params.cleanup.copy(minBlobArea = 4321),
                edge = Styles.default().params.edge.copy(sensitivity = 0.77f),
            )
            .sanitized()
        val d = Auto.decide(measured(Classify.SourceKind.TEXTURED, 0.9f, saturationSpread = 0.4f), tuned)

        assertTrue(d.applied)
        assertEquals(4321, d.params.cleanup.minBlobArea, "auto overwrote a hand-set blob floor")
        assertEquals(0.77f, d.params.edge.sensitivity, "auto overwrote a hand-set sensitivity")
        assertTrue(
            d.notes.any { it.contains("exactly as you set") && it.contains("minimum blob area") },
            "the kept knobs must be named: ${d.notes}",
        )
        assertNotEquals(
            tuned.preprocess.denoise, d.params.preprocess.denoise,
            "protecting two knobs must not freeze the whole tree",
        )
    }
}

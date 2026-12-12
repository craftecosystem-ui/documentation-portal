package com.fieldrepository.app.data

import com.fieldrepository.app.data.PhotoMeasure.applyHomography
import com.fieldrepository.app.data.PhotoMeasure.convertLength
import com.fieldrepository.app.data.PhotoMeasure.measureByRectification
import com.fieldrepository.app.data.PhotoMeasure.measureBySameScale
import com.fieldrepository.app.data.PhotoMeasure.roundToUncertainty
import com.fieldrepository.app.data.PhotoMeasure.solveHomography
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.pow
import kotlin.math.sqrt

class PhotoMeasureTest {

    private val tilt = Homography(1.2, 0.15, 300.0, 0.05, 1.1, 250.0, 0.0004, 0.0002, 1.0)

    private val handset = Homography(9.6, 1.2, 700.0, 0.4, 8.8, 500.0, 0.00035, 0.00018, 1.0)

    private val a4 = KnownRectangle(width = 210.0, height = 297.0, unit = "mm")

    private val a4Corners = listOf(
        MeasurePoint(0.0, 0.0),
        MeasurePoint(210.0, 0.0),
        MeasurePoint(210.0, 297.0),
        MeasurePoint(0.0, 297.0),
    )

    private fun projectAll(h: Homography, points: List<MeasurePoint>): List<MeasurePoint> =
        points.map { applyHomography(h, it) }

    private fun assertCloseTo(expected: Double, actual: Double, digits: Int, what: String = "") {
        assertEquals(what, expected, actual, 0.5 * 10.0.pow(-digits))
    }

    private fun measured(result: MeasureResult): MeasureResult.Measurement = when (result) {
        is MeasureResult.Measurement -> result
        is MeasureResult.Refusal -> throw AssertionError("expected a measurement, got: ${result.reason}")
    }

    private fun refusal(result: MeasureResult): MeasureResult.Refusal = when (result) {
        is MeasureResult.Refusal -> result
        is MeasureResult.Measurement -> throw AssertionError("expected a refusal, got ${result.value} ${result.unit}")
    }

    @Test
    fun `an exact scale of two returns exactly twice the reference length`() {
        val result = measured(
            measureBySameScale(
                reference = ScaleReference(MeasurePoint(100.0, 100.0), MeasurePoint(300.0, 100.0), 100.0, "mm"),
                target = MeasureSegment(MeasurePoint(100.0, 400.0), MeasurePoint(500.0, 400.0)),
            )
        )
        assertEquals(200.0, result.value, 0.0)
        assertEquals(200.0, result.referencePixels, 0.0)
        assertEquals(400.0, result.targetPixels, 0.0)
        assertEquals(PhotoMeasure.METHOD_SCALE, result.method)
        assertEquals("mm", result.unit)
    }

    @Test
    fun `at real handset resolution the rectified length is still exact`() {
        val imaged = projectAll(handset, a4Corners)
        for (corner in imaged) {
            assertTrue(corner.x > 0.0 && corner.x < 4000.0)
            assertTrue(corner.y > 0.0 && corner.y < 3000.0)
        }

        val (targetFrom, targetTo) =
            projectAll(handset, listOf(MeasurePoint(30.0, 40.0), MeasurePoint(150.0, 140.0)))
        val result = measured(measureByRectification(imaged, a4, MeasureSegment(targetFrom, targetTo)))
        assertCloseTo(156.20499351813308, result.value, 9)

        val recovered = solveHomography(imaged, a4Corners)
        assertNotNull(recovered)
        val fifth = applyHomography(recovered!!, applyHomography(handset, MeasurePoint(137.5, 88.25)))
        assertCloseTo(137.5, fifth.x, 9)
        assertCloseTo(88.25, fifth.y, 9)
    }

    @Test
    fun `collinear corners are refused with a reason and never with a number`() {
        val result = measureByRectification(
            corners = listOf(
                MeasurePoint(100.0, 100.0),
                MeasurePoint(200.0, 100.0),
                MeasurePoint(300.0, 100.0),
                MeasurePoint(400.0, 100.0),
            ),
            rectangle = a4,
            target = MeasureSegment(MeasurePoint(120.0, 200.0), MeasurePoint(260.0, 260.0)),
        )
        assertTrue(refusal(result).reason.length > 20)
        assertTrue(result is MeasureResult.Refusal)
    }

    @Test
    fun `corners marked in a crossing order are refused rather than folded`() {
        val imaged = projectAll(tilt, a4Corners)
        val result = measureByRectification(
            corners = listOf(imaged[0], imaged[1], imaged[3], imaged[2]),
            rectangle = a4,
            target = MeasureSegment(imaged[0], imaged[2]),
        )
        assertTrue(refusal(result).reason.contains("order"))
    }

    @Test
    fun `NaN and Infinity in, refusal out - never a finite-looking answer`() {
        val poisoned = measureBySameScale(
            reference = ScaleReference(MeasurePoint(Double.NaN, 0.0), MeasurePoint(200.0, 0.0), 100.0, "mm"),
            target = MeasureSegment(MeasurePoint(0.0, 50.0), MeasurePoint(400.0, 50.0)),
        )
        assertTrue(poisoned is MeasureResult.Refusal)

        val infinite = measureByRectification(
            corners = listOf(
                MeasurePoint(0.0, 0.0),
                MeasurePoint(Double.POSITIVE_INFINITY, 0.0),
                MeasurePoint(400.0, 500.0),
                MeasurePoint(0.0, 500.0),
            ),
            rectangle = a4,
            target = MeasureSegment(MeasurePoint(10.0, 10.0), MeasurePoint(20.0, 20.0)),
        )
        assertTrue(infinite is MeasureResult.Refusal)
    }

    @Test
    fun `the rounded proposal survives the unit conversion into a record column`() {
        val result = measured(
            measureBySameScale(
                reference = ScaleReference(MeasurePoint(0.0, 0.0), MeasurePoint(200.0, 0.0), 100.0, "mm"),
                target = MeasureSegment(MeasurePoint(0.0, 50.0), MeasurePoint(400.0, 50.0)),
                markSigmaPx = 3 / sqrt(2.0),
            )
        )
        val asCm = convertLength(result.value, result.unit, "cm")
        val doubtCm = convertLength(result.uncertainty, result.unit, "cm")
        assertNotNull(asCm)
        assertNotNull(doubtCm)
        assertCloseTo(20.0, asCm!!, 12)
        assertCloseTo(0.33541019662496847, doubtCm!!, 12)
        assertEquals(RoundedValue(20.0, 1), roundToUncertainty(asCm, doubtCm))
    }

    @Test
    fun `an exact tie rounds the way the browser rounds it, not the way the JVM reflexes do`() {
        val measurement = measured(
            measureBySameScale(
                reference = ScaleReference(MeasurePoint(0.0, 0.0), MeasurePoint(200.0, 0.0), 100.0, "mm"),
                target = MeasureSegment(MeasurePoint(0.0, 50.0), MeasurePoint(401.0, 50.0)),
            )
        )
        assertEquals(200.5, measurement.value, 0.0)

        val proposal = roundToUncertainty(measurement.value, measurement.uncertainty)
        assertEquals(0, proposal.decimals)
        assertEquals("Math.round(200.5) is 201", 201.0, proposal.value, 0.0)
        assertEquals(
            "BigDecimal HALF_EVEN makes 200.5 into 200",
            200.0,
            java.math.BigDecimal(200.5).setScale(0, java.math.RoundingMode.HALF_EVEN).toDouble(),
            0.0,
        )

        assertEquals(RoundedValue(0.13, 2), roundToUncertainty(0.125, 0.0335))
        assertEquals(
            "BigDecimal HALF_EVEN makes 0.125 into 0.12",
            0.12,
            java.math.BigDecimal(0.125).setScale(2, java.math.RoundingMode.HALF_EVEN).toDouble(),
            0.0,
        )

        assertEquals("-3", "%.0f".format(java.util.Locale.ROOT, PhotoMeasure.jsRound(-3.5)))
        assertEquals("-4", "%.0f".format(java.util.Locale.ROOT, -3.5))
    }

    @Test
    fun `converts between the units a record dimension can declare`() {
        assertCloseTo(100.0, convertLength(1.0, "m", "cm")!!, 12)
        assertCloseTo(25.0, convertLength(250.0, "mm", "cm")!!, 12)
        assertCloseTo(25.4, convertLength(1.0, "in", "mm")!!, 12)
        assertCloseTo(12.0, convertLength(30.48, "cm", "in")!!, 12)
        assertEquals(7.0, convertLength(7.0, "cm", "cm")!!, 0.0)
    }
}

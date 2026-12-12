package com.fieldrepository.app.ui

import com.fieldrepository.app.data.MeasurePoint
import com.fieldrepository.app.data.MeasureResult
import com.fieldrepository.app.data.MeasureSegment
import com.fieldrepository.app.data.PhotoMeasure
import com.fieldrepository.app.data.ProductCreateRequest
import com.fieldrepository.app.data.ScaleReference
import com.fieldrepository.app.data.ToolCreateRequest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Locale

class RecordMeasureFieldTest {

    @Test
    fun `every product dimension names a column the product request carries`() {
        val declared = ProductCreateRequest::class.java.declaredFields.map { it.name }.toSet()
        PRODUCT_MEASURE_DIMENSIONS.forEach { dimension ->
            assertTrue(
                "ProductCreateRequest has no `${dimension.column}` — the proposal would be dropped at save",
                dimension.column in declared,
            )
        }
    }

    @Test
    fun `every tool dimension names a column the tool request carries`() {
        val declared = ToolCreateRequest::class.java.declaredFields.map { it.name }.toSet()
        TOOL_MEASURE_DIMENSIONS.forEach { dimension ->
            assertTrue(
                "ToolCreateRequest has no `${dimension.column}` — the proposal would be dropped at save",
                dimension.column in declared,
            )
        }
    }

    @Test
    fun `the tool's unitless height column is never a measurement destination`() {
        assertTrue(
            "the tool form's unitless `height` must never be a measurement destination",
            TOOL_MEASURE_DIMENSIONS.none { it.column == "height" },
        )
        assertTrue(
            "the tool's unit-bearing `heightInches` must be one",
            TOOL_MEASURE_DIMENSIONS.any { it.column == "heightInches" },
        )
    }

    @Test
    fun `a measurement in millimetres reaches an inches box as the column can hold it`() {
        val measurement = PhotoMeasure.measureBySameScale(
            reference = ScaleReference(MeasurePoint(0.0, 0.0), MeasurePoint(1000.0, 0.0), 100.0, "mm"),
            target = MeasureSegment(MeasurePoint(0.0, 50.0), MeasurePoint(2000.0, 50.0)),
            markSigmaPx = PhotoMeasure.markSigmaForDisplayScale(4.0),
        ) as MeasureResult.Measurement

        assertEquals(200.0, measurement.value, 0.0)
        val converted = PhotoMeasure.convertLength(measurement.value, measurement.unit, "in")!!
        val doubt = PhotoMeasure.convertLength(measurement.uncertainty, measurement.unit, "in")!!
        val offered = formatRounded(PhotoMeasure.roundToUncertainty(converted, doubt))

        assertEquals("7.874", offered)
        assertEquals("7.87", recordProposalText(offered))
        assertNotNull(
            "and the researcher is told the third digit went",
            recordProposalNote(PRODUCT_MEASURE_DIMENSIONS.first(), offered),
        )
        assertEquals(PhotoMeasure.METHOD_SCALE, measurement.method)
    }

    @Test
    fun `the proposal text is not spelled by the handset's locale`() {
        val original = Locale.getDefault()
        try {
            Locale.setDefault(Locale.GERMANY)
            assertEquals("7.874", formatRounded(PhotoMeasure.roundToUncertainty(7.874015, 0.005)))
            assertEquals(
                "and it still parses back as a number, which is what the form does with it",
                7.874,
                formatRounded(PhotoMeasure.roundToUncertainty(7.874015, 0.005)).toDouble(),
                0.0,
            )
            assertEquals("7.87", recordProposalText(formatRounded(PhotoMeasure.roundToUncertainty(7.874015, 0.005))))
        } finally {
            Locale.setDefault(original)
        }
    }
}

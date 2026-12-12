package com.fieldrepository.app.data

import com.fieldrepository.app.ui.measuredPhotoScale
import com.fieldrepository.app.ui.trace.TraceScaleFrame
import com.fieldrepository.app.ui.trace.traceMmPerPx
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ExportScaleTest {

    @Test fun aPhotoScaleFollowsTheDecodeAndSurvivesACrop() {
        val scale = ExportScale.scaleFromReference(400.0, 100.0)
        val frame = TraceScaleFrame(8192, 6144, 4096, 3072, straightened = false, cropped = true)
        assertEquals(0.5, traceMmPerPx(scale, frame, rectified = false)!!, 1e-12)
    }

    @Test fun anyRectificationLeavesAPhotoScaleMeaningless() {
        val scale = ExportScale.scaleFromReference(400.0, 100.0)
        val plain = TraceScaleFrame(1600, 1200, 1600, 1200, straightened = false, cropped = false)
        assertNull(traceMmPerPx(scale, plain, rectified = true))
        assertNull(traceMmPerPx(scale, plain.copy(straightened = true), rectified = false))
        assertNull(traceMmPerPx(null, plain, rectified = false))
        assertNull(traceMmPerPx(scale, null, rectified = false))
    }

    @Test fun aMeasurementOnAReducedCopyIsCountedInOriginalPixels() {
        val scale = measuredPhotoScale(
            referencePixels = 200.0,
            length = 10.0,
            unit = "cm",
            shownWidth = 2048f,
            shownHeight = 1536f,
            photoWidth = 4096,
            photoHeight = 3072,
        )
        assertEquals(0.25, scale!!.mmPerPx, 1e-12)
        assertNull(measuredPhotoScale(200.0, null, "mm", 2048f, 1536f, 4096, 3072))
        assertNull(measuredPhotoScale(200.0, 10.0, "furlong", 2048f, 1536f, 4096, 3072))
        assertNull(measuredPhotoScale(200.0, 10.0, "mm", 0f, 0f, 4096, 3072))
    }
}

package com.fieldrepository.app.data

import com.offlinetracer.pipeline.CleanPhotoParams
import com.offlinetracer.pipeline.CleanPhotoReport
import kotlinx.serialization.json.double
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant

class CleanPhotoTest {
    private fun media(
        id: String,
        derivedFromId: String? = null,
        copies: List<String> = emptyList(),
        type: String = "IMAGE",
        url: String? = "https://example.test/$id.jpg",
        linkedRecordType: String? = "product",
    ) = MediaFileDto(
        id = id,
        originalFilename = "$id.jpg",
        mediaType = type,
        url = url,
        linkedRecordType = linkedRecordType,
        derivedFromId = derivedFromId,
        derivedCopyIds = copies,
    )

    private fun report() = CleanPhotoReport(
        method = "CLEAN_PHOTO",
        engineVersion = "1.1.0",
        params = CleanPhotoParams("AUTO", 1.0, true, false, "BILATERAL", 0.02),
        sigmaYBefore = 6.5,
        sigmaYAfter = 1.25,
        sigmaCb = 2.0,
        sigmaCr = 2.5,
        blockiness = 0.1,
        deblocked = false,
        flattened = false,
        width = 2,
        height = 1,
    )

    @Test
    fun theReportIsSentWithTheEngineSerialNames() {
        val body = cleanPhotoDerivation(report())
        assertEquals("CLEAN_PHOTO", body["method"]!!.jsonPrimitive.content)
        assertEquals("1.1.0", body["engineVersion"]!!.jsonPrimitive.content)
        assertEquals(6.5, body["sigmaY_before"]!!.jsonPrimitive.double, 0.0)
        assertEquals(1.25, body["sigmaY_after"]!!.jsonPrimitive.double, 0.0)
        assertEquals("BILATERAL", body["params"]!!.jsonObject["appliedMode"]!!.jsonPrimitive.content)
    }

    @Test
    fun aCopySavedOfflineQueuesOnTheOriginalsRecordOrOnTheOriginalItself() {
        assertEquals("product" to "p-1", CleanPhotoCopy.queueTarget(media("a").copy(linkedRecordId = "p-1")))
        assertEquals("media" to "a", CleanPhotoCopy.queueTarget(media("a", linkedRecordType = null)))
        assertEquals("media" to "a", CleanPhotoCopy.queueTarget(media("a", linkedRecordType = " ").copy(linkedRecordId = "")))
        assertEquals("Cleaned copy of a.jpg", CleanPhotoCopy.queueLabel(media("a")))
    }

    @Test
    fun onlyAnUnreachableNetworkKeepsTheCopyOnThePhone() {
        val refused = java.io.IOException("refused", java.net.ConnectException("no route"))
        assertTrue(CleanPhotoCopy.keepsOffline(refused, online = true))
        assertTrue(CleanPhotoCopy.keepsOffline(java.net.UnknownHostException("api"), online = true))
        assertTrue(CleanPhotoCopy.keepsOffline(RequestBackoffException(), online = true))
        assertTrue(CleanPhotoCopy.keepsOffline(IllegalStateException("x"), online = false))
        assertFalse(CleanPhotoCopy.keepsOffline(IllegalStateException("x"), online = true))
        assertFalse(CleanPhotoCopy.keepsOffline(java.io.IOException("reset"), online = true))
    }

    @Test
    fun theCopyIsNamedThroughTheNamingHelper() {
        val at = Instant.parse("2026-12-11T05:30:00Z")
        assertEquals("FieldRepository_Product_2026-12-11_1100_Cleaned-Photo.jpg", CleanPhotoCopy.fileName(media("a"), at))
        assertEquals(
            "FieldRepository_2026-12-11_1100_Cleaned-Photo.jpg",
            CleanPhotoCopy.fileName(media("a", linkedRecordType = null), at),
        )
    }
}

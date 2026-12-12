package com.fieldrepository.app.data

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Test
import java.io.File
import java.nio.file.Files

class CleanPhotoOutboxTest {
    private val dir: File = Files.createTempDirectory("clean-outbox-test").toFile()
    private val queue = File(dir, "queue.json")
    private val wire = Json { ignoreUnknownKeys = true; explicitNulls = false }

    private val derivation = JsonObject(
        mapOf(
            "method" to JsonPrimitive("CLEAN_PHOTO"),
            "engineVersion" to JsonPrimitive("1.1.0"),
            "sigmaY_before" to JsonPrimitive(6.5),
            "sigmaY_after" to JsonPrimitive(1.25),
        )
    )

    @After
    fun cleanUp() {
        dir.deleteRecursively()
    }

    private fun PendingMedia.body(): JsonObject = wire.encodeToJsonElement(
        MediaCompleteRequest.serializer(),
        completeRequest(
            filename = "FieldRepository_Product_2026-12-12_1100_Cleaned-Photo.jpg",
            sizeBytes = 2048,
            objectKey = "media/u1/k/FieldRepository_Product_2026-12-12_1100_Cleaned-Photo.jpg",
            bucket = "b",
            url = null,
            linkedRecordType = "product",
            linkedRecordId = "p-1",
        )
    ).jsonObject

    @Test
    fun aQueuedCleanedCopyCarriesItsOriginalToTheCompleteBody() {
        val entry = PendingEntry(
            id = "e2",
            type = "product",
            payloadJson = "",
            label = "Cleaned copy of a.jpg",
            createdAt = "2026-12-12T05:30:00Z",
            kind = OutboxKind.ATTACH,
            targetId = "p-1",
            createdId = "p-1",
            media = listOf(
                PendingMedia(
                    localPath = "/x/outbox/media/c.jpg",
                    originalFilename = "FieldRepository_Product_2026-12-12_1100_Cleaned-Photo.jpg",
                    mimeType = "image/jpeg",
                    mediaType = "IMAGE",
                    overrideBaseName = "FieldRepository_Product_2026-12-12_1100_Cleaned-Photo",
                    processing = emptyList(),
                    linkedType = "product",
                    capturedAt = "2026-12-12T05:30:00Z",
                    derivedFromId = "m-1",
                    derivation = derivation,
                )
            ),
        )
        OfflineQueueFile.write(queue, listOf(entry))
        val read = OfflineQueueFile.read(queue) { throw AssertionError(it) }.single()
        assertEquals(entry, read)
        val body = read.media.single().body()
        assertEquals("m-1", body["derivedFromId"]!!.jsonPrimitive.content)
        assertEquals(derivation, body["derivation"])
        assertEquals("product", body["linkedRecordType"]!!.jsonPrimitive.content)
        assertEquals("p-1", body["linkedRecordId"]!!.jsonPrimitive.content)
        assertEquals(0, (body["processingRequests"] as? JsonArray)?.size ?: 0)
    }
}

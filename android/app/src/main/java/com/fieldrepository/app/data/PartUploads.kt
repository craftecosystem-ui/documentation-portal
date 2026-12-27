package com.fieldrepository.app.data

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import java.io.IOException
import java.io.InputStream
import java.security.MessageDigest
import java.util.concurrent.atomic.AtomicLong

const val PART_COMPLETE_RESTART_AFTER = 3

private const val SMALLEST_PART_BYTES = 5L * 1024 * 1024

private const val PARTS_BEFORE_GROWING = 128

fun partSizeFor(sizeBytes: Long, serverPartSize: Long): Long =
    minOf(serverPartSize, maxOf(SMALLEST_PART_BYTES, (sizeBytes + PARTS_BEFORE_GROWING - 1) / PARTS_BEFORE_GROWING))

object LandedUploads {
    private val landed = AtomicLong()

    fun mark() {
        landed.incrementAndGet()
    }

    fun count(): Long = landed.get()
}

class PartLayout(val sizeBytes: Long, val partSize: Long) {
    val count: Int = ((sizeBytes + partSize - 1) / partSize).toInt()

    fun offset(partNumber: Int): Long = (partNumber - 1).toLong() * partSize

    fun length(partNumber: Int): Long = minOf(partSize, sizeBytes - offset(partNumber))

    fun missing(done: Collection<Int>): List<Int> {
        val held = done.toSet()
        return (1..count).filter { it !in held }
    }
}

suspend fun sendMissingParts(layout: PartLayout, done: Collection<Int>, send: suspend (partNumber: Int) -> Unit) {
    for (partNumber in layout.missing(done)) {
        currentCoroutineContext().ensureActive()
        send(partNumber)
        LandedUploads.mark()
    }
}

@Serializable
data class SentPart(val partNumber: Int, val etag: String, val sha256: String)

@Serializable
data class PartUpload(
    val objectKey: String,
    val uploadId: String,
    val bucket: String,
    val partSize: Long,
    val sizeBytes: Long,
    val partsDone: List<SentPart> = emptyList(),
    val completeFailures: Int = 0,
    val assembled: Boolean = false,
    val publicUrl: String? = null,
    val contentSha256: String? = null
)

fun landedUpload(objectKey: String, bucket: String, publicUrl: String?, contentSha256: String?, sizeBytes: Long): PartUpload =
    PartUpload(
        objectKey = objectKey,
        uploadId = "",
        bucket = bucket,
        partSize = sizeBytes,
        sizeBytes = sizeBytes,
        assembled = true,
        publicUrl = publicUrl,
        contentSha256 = contentSha256
    )

class PartResume(val saved: PartUpload?, val save: suspend (PartUpload?) -> Unit) {
    fun landed(sizeBytes: Long): PartUpload? = saved?.takeIf { it.assembled && it.sizeBytes == sizeBytes }
}

class PartUploadGone(message: String) : IOException(message)

class PartSourceChanged(message: String) : IOException(message)

interface PartStore {
    suspend fun start(): PartUpload
    suspend fun put(upload: PartUpload, partNumber: Int, bytes: ByteArray, onSent: (Long) -> Unit): String
    suspend fun assemble(upload: PartUpload): PartUpload
    suspend fun discard(upload: PartUpload)
}

suspend fun sendResumableParts(
    sizeBytes: Long,
    open: () -> InputStream,
    resume: PartResume,
    store: PartStore,
    onProgress: ((sent: Long, total: Long) -> Unit)? = null
): PartUpload {
    val saved = resume.saved
    val save = resume.save
    val kept = saved?.takeIf { it.sizeBytes == sizeBytes }
    if (saved != null && kept == null) restartParts(saved, store, save)
    if (kept != null && kept.assembled) return kept
    var upload = kept ?: store.start().also { save(it) }
    val whole = MessageDigest.getInstance("SHA-256")
    try {
        withContext(Dispatchers.IO) {
            open().use { input ->
                val reader = PartReader(input, PartLayout(sizeBytes, upload.partSize), whole)
                sendMissingParts(reader.layout, upload.partsDone.map { it.partNumber }) { partNumber ->
                    val bytes = reader.readThrough(partNumber, upload.partsDone)
                    val base = reader.layout.offset(partNumber)
                    val etag = store.put(upload, partNumber, bytes) { sent -> onProgress?.invoke(base + sent, sizeBytes) }
                    upload = upload.copy(partsDone = upload.partsDone + SentPart(partNumber, etag, sha256Hex(bytes)))
                    save(upload)
                }
                reader.readRest(upload.partsDone)
            }
        }
    } catch (gone: PartUploadGone) {
        save(null)
        throw gone
    } catch (changed: PartSourceChanged) {
        restartParts(upload, store, save)
        throw changed
    }
    upload = upload.copy(contentSha256 = "sha256:" + whole.digest().toHex())
    val assembled = try {
        store.assemble(upload)
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (failure: Exception) {
        val tries = upload.completeFailures + 1
        if (tries >= PART_COMPLETE_RESTART_AFTER) {
            restartParts(upload, store, save)
        } else {
            save(upload.copy(completeFailures = tries))
        }
        throw failure
    }
    return assembled.copy(assembled = true, completeFailures = 0).also { save(it) }
}

private suspend fun restartParts(upload: PartUpload, store: PartStore, save: suspend (PartUpload?) -> Unit) {
    if (!upload.assembled) {
        val _ = attempt { store.discard(upload) }
    }
    save(null)
}

private class PartReader(private val input: InputStream, val layout: PartLayout, private val whole: MessageDigest) {
    private var next = 1

    fun readThrough(partNumber: Int, done: List<SentPart>): ByteArray {
        while (next < partNumber) verify(next, read(next), done)
        return read(partNumber)
    }

    fun readRest(done: List<SentPart>) {
        while (next <= layout.count) verify(next, read(next), done)
    }

    private fun read(partNumber: Int): ByteArray {
        val length = layout.length(partNumber).toInt()
        val bytes = ByteArray(length)
        var filled = 0
        while (filled < length) {
            val got = input.read(bytes, filled, length - filled)
            if (got < 0) throw PartSourceChanged("The file is shorter than when it was queued.")
            filled += got
        }
        whole.update(bytes)
        next = partNumber + 1
        return bytes
    }

    private fun verify(partNumber: Int, bytes: ByteArray, done: List<SentPart>) {
        val expected = done.firstOrNull { it.partNumber == partNumber }?.sha256 ?: return
        if (expected != sha256Hex(bytes)) throw PartSourceChanged("The file changed after part of it was sent.")
    }
}

private fun sha256Hex(bytes: ByteArray): String = MessageDigest.getInstance("SHA-256").digest(bytes).toHex()

private fun ByteArray.toHex(): String = joinToString("") { "%02x".format(it.toInt() and 0xff) }

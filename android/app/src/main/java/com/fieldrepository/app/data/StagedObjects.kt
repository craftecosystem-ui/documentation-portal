package com.fieldrepository.app.data

import kotlinx.coroutines.Job
import kotlinx.coroutines.cancelAndJoin
import java.util.concurrent.ConcurrentHashMap

class StagedSend internal constructor(internal val job: Job?) {
    @Volatile internal var progress: PartUpload? = null
    @Volatile internal var adopted: Boolean = false
}

object StagedObjects {
    private val deleted = ConcurrentHashMap.newKeySet<String>()
    private val kept = ConcurrentHashMap<String, StagedMedia>()
    private val sending = ConcurrentHashMap<String, StagedSend>()
    private val parked = ConcurrentHashMap<String, PartUpload>()
    private val handOver = Any()

    fun claimDelete(objectKey: String): Boolean {
        if (!deleted.add(objectKey)) return false
        kept.entries.removeIf { it.value.objectKey == objectKey }
        parked.entries.removeIf { it.value.objectKey == objectKey }
        return true
    }

    fun keep(source: String, staged: StagedMedia) {
        if (staged.objectKey !in deleted) kept[source] = staged
    }

    fun kept(source: String): StagedMedia? = kept[source]?.takeIf { it.objectKey !in deleted }

    fun settled(objectKey: String) {
        kept.entries.removeIf { it.value.objectKey == objectKey }
    }

    fun parked(source: String): PartUpload? = parked[source]?.takeIf { it.objectKey !in deleted }

    fun park(source: String, upload: PartUpload) {
        synchronized(handOver) {
            if (upload.objectKey !in deleted) parked[source] = upload
        }
    }

    fun unpark(source: String): PartUpload? = synchronized(handOver) { parked.remove(source) }?.takeIf { it.objectKey !in deleted }

    fun begin(source: String, job: Job?): StagedSend = synchronized(handOver) {
        StagedSend(job).also { send ->
            send.progress = parked.remove(source)?.takeIf { it.objectKey !in deleted }
            sending[source] = send
        }
    }

    fun ended(source: String, send: StagedSend, staged: StagedMedia?) {
        synchronized(handOver) {
            sending.remove(source, send)
            val progress = send.progress
            if (!send.adopted && staged != null) keep(source, staged)
            if (!send.adopted && staged == null && progress != null) park(source, progress)
        }
    }

    suspend fun adopt(source: String, checksumOf: suspend (String) -> String?): PartUpload? {
        val send = synchronized(handOver) { sending.remove(source)?.also { it.adopted = true } }
        if (send != null) {
            send.job?.cancelAndJoin()
            return send.progress?.takeIf { it.objectKey !in deleted }
        }
        val staged = synchronized(handOver) { kept.remove(source) }?.takeIf { it.objectKey !in deleted } ?: return unpark(source)
        return landedUpload(staged.objectKey, staged.bucket, staged.publicUrl, checksumOf(staged.objectKey), staged.sizeBytes)
    }

    fun reset() {
        deleted.clear()
        kept.clear()
        sending.clear()
        parked.clear()
    }
}

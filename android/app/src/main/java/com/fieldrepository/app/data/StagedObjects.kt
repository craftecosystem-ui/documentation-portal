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
    private val handOver = Any()

    fun claimDelete(objectKey: String): Boolean {
        if (!deleted.add(objectKey)) return false
        kept.entries.removeIf { it.value.objectKey == objectKey }
        return true
    }

    fun keep(source: String, staged: StagedMedia) {
        if (staged.objectKey !in deleted) kept[source] = staged
    }

    fun kept(source: String): StagedMedia? = kept[source]?.takeIf { it.objectKey !in deleted }

    fun settled(objectKey: String) {
        kept.entries.removeIf { it.value.objectKey == objectKey }
    }

    fun begin(source: String, job: Job?): StagedSend = StagedSend(job).also { sending[source] = it }

    fun ended(source: String, send: StagedSend, staged: StagedMedia?): Boolean = synchronized(handOver) {
        sending.remove(source, send)
        if (!send.adopted && staged != null) keep(source, staged)
        !send.adopted
    }

    suspend fun adopt(source: String, checksumOf: suspend (String) -> String?): PartUpload? {
        val send = synchronized(handOver) { sending.remove(source)?.also { it.adopted = true } }
        if (send != null) {
            send.job?.cancelAndJoin()
            return send.progress?.takeIf { it.objectKey !in deleted }
        }
        val staged = synchronized(handOver) { kept.remove(source) }?.takeIf { it.objectKey !in deleted } ?: return null
        return landedUpload(staged.objectKey, staged.bucket, staged.publicUrl, checksumOf(staged.objectKey), staged.sizeBytes)
    }

    fun reset() {
        deleted.clear()
        kept.clear()
        sending.clear()
    }
}

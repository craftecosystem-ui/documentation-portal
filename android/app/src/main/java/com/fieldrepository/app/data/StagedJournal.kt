package com.fieldrepository.app.data

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File
import java.util.UUID

@Serializable
internal data class StagedObject(
    val objectKey: String,
    val owner: String,
    val checksum: String? = null,
    val uploadId: String? = null,
    val account: String? = null
) {
    fun concerns(signedIn: String?): Boolean = account == null || account == signedIn
}

object StagedJournal {
    private val owner = UUID.randomUUID().toString()

    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }
    private val mutex = Mutex()

    @Volatile
    private var appContext: Context? = null

    private fun file(context: Context): File = File(context.filesDir, "staged-objects.json")

    private fun read(context: Context): List<StagedObject> {
        val file = file(context)
        if (!file.exists()) return emptyList()
        return attempt { json.decodeFromString<List<StagedObject>>(file.readText()) }.getOrDefault(emptyList())
    }

    private fun write(context: Context, entries: List<StagedObject>) {
        if (entries.isEmpty()) file(context).delete()
        else writeFileAtomically(file(context), json.encodeToString(entries).toByteArray())
    }

    suspend fun record(
        context: Context,
        objectKey: String,
        checksum: String? = null,
        uploadId: String? = null,
        account: String? = null
    ): Unit =
        withContext(Dispatchers.IO) {
            mutex.withLock {
                appContext = context.applicationContext
                val entries = read(context)
                val existing = entries.firstOrNull { it.objectKey == objectKey }
                write(
                    context,
                    entries.filterNot { it.objectKey == objectKey } + StagedObject(
                        objectKey = objectKey,
                        owner = owner,
                        checksum = checksum ?: existing?.checksum,
                        uploadId = uploadId ?: existing?.uploadId,
                        account = account ?: existing?.account
                    )
                )
            }
        }

    suspend fun checksumFor(objectKey: String): String? = withContext(Dispatchers.IO) {
        mutex.withLock {
            val context = appContext ?: return@withLock null
            read(context).firstOrNull { it.objectKey == objectKey }?.checksum
        }
    }

    suspend fun drop(objectKey: String): Unit = withContext(Dispatchers.IO) {
        mutex.withLock {
            val context = appContext ?: return@withLock
            val entries = read(context)
            if (entries.any { it.objectKey == objectKey }) write(context, entries.filterNot { it.objectKey == objectKey })
        }
    }

    suspend fun sweep(context: Context, account: String?, delete: suspend (objectKey: String, uploadId: String?, ours: Boolean) -> Boolean): Int {
        val orphans = withContext(Dispatchers.IO) {
            mutex.withLock {
                appContext = context.applicationContext
                read(context).filter { it.owner != owner && it.concerns(account) }
            }
        }
        var reclaimed = 0
        for (orphan in orphans) {
            if (delete(orphan.objectKey, orphan.uploadId, orphan.account != null)) {
                drop(orphan.objectKey)
                reclaimed++
            }
        }
        return reclaimed
    }
}

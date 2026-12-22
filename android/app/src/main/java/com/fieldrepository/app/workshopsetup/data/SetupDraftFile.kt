package com.fieldrepository.app.workshopsetup.data

import android.content.Context
import com.fieldrepository.app.data.attempt
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File
import java.io.FileOutputStream
import java.security.MessageDigest
import java.time.Instant

@Serializable
data class StoredSetupDraft(
    val draft: WorkshopSetupDraft,
    val step: Int = 0,
    val savedAt: String = "",
)

class SetupDraftFile(context: Context, userId: String) {
    private val file = File(File(context.applicationContext.filesDir, DIRECTORY), "${ownerSegment(userId)}.json")

    suspend fun load(): StoredSetupDraft? = withContext(Dispatchers.IO) {
        attempt {
            if (file.isFile) json.decodeFromString(StoredSetupDraft.serializer(), file.readText()) else null
        }.getOrNull()
    }

    fun save(draft: WorkshopSetupDraft, step: Int) {
        val text = json.encodeToString(StoredSetupDraft.serializer(), StoredSetupDraft(draft, step, Instant.now().toString()))
        val _ = writes.trySend { write(text) }
    }

    fun clear() {
        val _ = writes.trySend { val _ = file.delete() }
    }

    private fun write(text: String) {
        val folder = file.parentFile ?: return
        val _ = folder.mkdirs()
        val temp = File(folder, "${file.name}.writing")
        FileOutputStream(temp).use { out ->
            out.write(text.toByteArray())
            out.flush()
            out.fd.sync()
        }
        if (!temp.renameTo(file)) {
            val _ = file.delete()
            val _ = temp.renameTo(file)
        }
    }

    private companion object {
        const val DIRECTORY = "workshop-setup-drafts"
        val json = Json { ignoreUnknownKeys = true; explicitNulls = false }
        val writes = Channel<() -> Unit>(Channel.UNLIMITED)

        init {
            CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
                for (write in writes) {
                    val _ = attempt { write() }
                }
            }
        }

        fun ownerSegment(userId: String): String =
            MessageDigest.getInstance("SHA-256").digest(userId.toByteArray()).take(12).joinToString("") { "%02x".format(it) }
    }
}

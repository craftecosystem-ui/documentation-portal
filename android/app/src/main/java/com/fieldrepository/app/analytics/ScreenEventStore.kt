package com.fieldrepository.app.analytics

import com.fieldrepository.app.data.ApiClient
import com.fieldrepository.app.data.attempt
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import java.io.File
import java.io.FileOutputStream
import java.nio.file.Files
import java.nio.file.StandardCopyOption

@Serializable
internal data class StoredScreenEvent(
    val id: String,
    val screen: String,
    val action: String,
    val durationMs: Long? = null,
    val at: String,
    val owner: String? = null,
) {
    fun wire(): ScreenEventDto = ScreenEventDto(id = id, screen = screen, action = action, durationMs = durationMs, at = at)
}

internal class ScreenEventStore(private val directory: File) {
    private val file = File(directory, FILE_NAME)
    private val events = ArrayList<StoredScreenEvent>()
    private val writing = Any()
    private var loaded = false
    private var dirty = false

    @Synchronized
    fun add(event: StoredScreenEvent) {
        events.add(event)
        trim()
        dirty = true
    }

    @Synchronized
    fun size(): Int = events.size

    @Synchronized
    fun batch(owner: String?, limit: Int): List<StoredScreenEvent> {
        if (owner != null && events.removeAll { it.owner != null && it.owner != owner }) dirty = true
        return events.asSequence().filter { it.owner == null || it.owner == owner }.take(limit).toList()
    }

    @Synchronized
    fun forget(owner: String) {
        if (events.removeAll { it.owner == owner }) dirty = true
    }

    @Synchronized
    fun remove(sent: List<StoredScreenEvent>) {
        val ids = sent.mapTo(HashSet()) { it.id }
        if (events.removeAll { it.id in ids }) dirty = true
    }

    fun load() {
        if (synchronized(this) { loaded }) return
        val read = attempt {
            if (file.isFile) ApiClient.json.decodeFromString(LIST, file.readText()) else emptyList()
        }.getOrDefault(emptyList())
        synchronized(this) {
            if (loaded) return
            loaded = true
            val held = events.mapTo(HashSet()) { it.id }
            events.addAll(0, read.filter { it.id !in held })
            trim()
        }
    }

    fun persist() {
        load()
        synchronized(writing) {
            val snapshot = synchronized(this) {
                if (!dirty) return
                dirty = false
                events.toList()
            }
            val written = attempt {
                directory.mkdirs()
                val temp = File(directory, "$FILE_NAME.tmp")
                FileOutputStream(temp).use { out ->
                    out.write(ApiClient.json.encodeToString(LIST, snapshot).toByteArray(Charsets.UTF_8))
                    out.fd.sync()
                }
                Files.move(temp.toPath(), file.toPath(), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE)
            }
            if (written.isFailure) synchronized(this) { dirty = true }
        }
    }

    private fun trim() {
        if (events.size > MAX_EVENTS) events.subList(0, events.size - MAX_EVENTS).clear()
    }

    private companion object {
        const val FILE_NAME = "screen-events.json"
        const val MAX_EVENTS = 1_000
        val LIST = ListSerializer(StoredScreenEvent.serializer())
    }
}

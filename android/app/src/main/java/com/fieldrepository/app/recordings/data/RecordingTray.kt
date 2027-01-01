package com.fieldrepository.app.recordings.data

import android.content.Context
import android.net.Uri
import com.fieldrepository.app.data.AppScope
import com.fieldrepository.app.data.ConnectivityObserver
import com.fieldrepository.app.data.OfflineOutbox
import com.fieldrepository.app.data.OutboxUploads
import com.fieldrepository.app.data.PendingMedia
import com.fieldrepository.app.data.PhoneTooFull
import com.fieldrepository.app.data.attempt
import com.fieldrepository.app.data.fileNameOf
import com.fieldrepository.app.data.fileSizeOf
import com.fieldrepository.app.recording.Remuxer
import com.fieldrepository.app.recordings.portal.RecordingsPortal
import com.fieldrepository.app.transcript.data.SpokenLanguages
import com.fieldrepository.app.transcript.data.UploadTranscribe
import java.io.File
import java.io.FileNotFoundException
import java.security.DigestInputStream
import java.security.MessageDigest
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

@Serializable
data class TrayRow(
    val key: String,
    val name: String,
    val size: Long?,
    val type: String,
    val path: String? = null,
    val sha256: String? = null,
    val refused: String? = null,
    val here: AlreadyHere? = null,
    val twin: String? = null,
    val checked: Boolean = false,
    val ticked: Boolean = true,
    val language: String = SpokenLanguages.AUTO,
    val isPrivate: Boolean = false,
    val soundTaken: Boolean = false,
) {
    val tickable: Boolean get() = refused == null && here == null
    val chosen: Boolean get() = tickable && ticked
    val ready: Boolean get() = path != null && sha256 != null && checked
    val soundOnly: Boolean get() = UploadTranscribe.kindOf(type) == UploadTranscribe.VIDEO && (size ?: 0) > TrayRules.MAX_BYTES
}

object TrayRules {
    fun lines(before: String?, line: String): String = (before?.lines().orEmpty() + line).distinct().joinToString("\n")

    const val MAX_BYTES = 1024L * 1024 * 1024

    const val NESTED = "An archive inside the archive. Unpack it first, then add it."
    const val NO_SOUND = "Not a sound recording or a video."
    const val EMPTY = "This file is empty."
    const val TOO_LARGE = "Larger than 1 GB. Split it into shorter parts."
    const val SOUND_TOO_LARGE = "Its sound alone is larger than 1 GB. Split the video into shorter parts."
    const val SOUND_STAYS = "This device can't take the sound out of this video. Take it out with another program and add the sound."
    const val NOT_OPENED = "This file couldn't be opened."
    const val CUT_OFF = "Cut off before it was kept on this device. Choose it again."
    const val EMPTY_ARCHIVE = "There is no file in this archive."

    private val TYPES = mapOf(
        "m4a" to "audio/mp4", "mp3" to "audio/mpeg", "wav" to "audio/wav", "aac" to "audio/aac", "ogg" to "audio/ogg",
        "oga" to "audio/ogg", "opus" to "audio/ogg", "flac" to "audio/flac", "amr" to "audio/amr", "weba" to "audio/webm",
        "mp4" to "video/mp4", "m4v" to "video/mp4", "mov" to "video/quicktime", "webm" to "video/webm",
        "mkv" to "video/x-matroska", "3gp" to "video/3gpp", "avi" to "video/x-msvideo",
    )

    fun typeOf(name: String, given: String?): String {
        val told = given?.trim()?.lowercase().orEmpty()
        if (UploadTranscribe.eligible(told)) return told
        return TYPES[name.substringAfterLast('.', "").lowercase()] ?: told
    }

    fun refusal(name: String, size: Long?, type: String, archived: Boolean): String? = when {
        archived && ArchiveRules.isArchive(name) -> NESTED
        !UploadTranscribe.eligible(type) -> NO_SOUND
        size == 0L -> EMPTY
        UploadTranscribe.kindOf(type) == UploadTranscribe.AUDIO && (size ?: 0) > MAX_BYTES -> TOO_LARGE
        else -> null
    }

    fun row(name: String, size: Long?, given: String?, archived: Boolean, language: String): TrayRow {
        val type = typeOf(name, given)
        val refused = refusal(name, size, type, archived)
        return TrayRow(UUID.randomUUID().toString(), name, size, type, refused = refused, ticked = refused == null, language = language)
    }

    private val SAID_ONCE = setOf(
        NESTED, NO_SOUND, EMPTY, EMPTY_ARCHIVE, ArchiveRules.LOCKED, ArchiveRules.DAMAGED, ArchiveRules.TOO_LARGE, ArchiveRules.TOO_MANY,
    )

    fun soundSent(name: String) = "${name.substringBeforeLast('.')}: only its sound is sent. Keep the video."

    fun returned(rows: List<TrayRow>, kept: (String) -> Boolean): List<TrayRow> = rows.filterNot { it.refused in SAID_ONCE }.map { row ->
        when {
            row.refused != null -> row
            row.path == null || row.soundOnly || !kept(row.path) -> row.copy(refused = CUT_OFF, ticked = false, path = null)
            else -> row.copy(checked = row.sha256 != null)
        }
    }

    fun checked(rows: List<TrayRow>, key: String, here: AlreadyHere?, waiting: Map<String, String>): List<TrayRow> {
        val row = rows.firstOrNull { it.key == key } ?: return rows
        val twin = row.sha256?.let { sha -> rows.firstOrNull { it.key != key && it.sha256 == sha && it.refused == null }?.name ?: waiting[sha] }
        return rows.map { if (it.key == key) row.copy(checked = true, here = here, twin = twin, ticked = row.ticked && here == null && twin == null) else it }
    }
}

object RecordingTray {
    private val json = Json { ignoreUnknownKeys = true }
    private val copying = Mutex()
    private val sending = Mutex()
    private val writing = Any()
    private val saving = Any()
    private val state = MutableStateFlow<List<TrayRow>>(emptyList())
    private val busy = MutableStateFlow(0)
    private val said = MutableStateFlow<String?>(null)
    private val sounds = MutableStateFlow<String?>(null)

    @Volatile
    private var owner: String? = null

    val rows: StateFlow<List<TrayRow>> = state.asStateFlow()
    val opening: StateFlow<Int> = busy.asStateFlow()
    val problem: StateFlow<String?> = said.asStateFlow()
    val soundsSent: StateFlow<String?> = sounds.asStateFlow()

    private fun folder(context: Context, user: String) = File(context.filesDir, "recordings/$user").apply { mkdirs() }

    private fun file(context: Context, user: String) = File(folder(context, user), "tray.json")

    suspend fun open(context: Context): Unit = withContext(Dispatchers.IO) {
        val app = context.applicationContext
        val user = RecordingsPortal.userId(app) ?: return@withContext
        synchronized(saving) {
            if (owner == user) return@withContext
            val kept = attempt { json.decodeFromString<List<TrayRow>>(file(app, user).readText()) }.getOrDefault(emptyList())
            val rows = TrayRules.returned(kept) { File(it).isFile }
            synchronized(writing) {
                owner = user
                state.value = rows
            }
            said.value = null
            sounds.value = null
            val named = rows.mapNotNull { it.path }.toSet()
            folder(app, user).listFiles()?.forEach { if (it.isFile && it.name != "tray.json" && it.absolutePath !in named) it.delete() }
        }
    }

    private fun show(user: String, edit: (List<TrayRow>) -> List<TrayRow>) = synchronized(writing) {
        if (owner == user) state.update(edit)
    }

    private fun store(context: Context, user: String) = synchronized(saving) {
        val rows = synchronized(writing) { state.value.takeIf { owner == user } } ?: return@synchronized
        val target = file(context.applicationContext, user)
        val next = File(target.parentFile, "tray.next")
        val _ = attempt {
            next.writeText(json.encodeToString(rows))
            java.nio.file.Files.move(next.toPath(), target.toPath(), java.nio.file.StandardCopyOption.REPLACE_EXISTING)
        }
    }

    private fun change(context: Context, user: String, edit: (List<TrayRow>) -> List<TrayRow>) {
        show(user, edit)
        store(context, user)
    }

    fun edit(context: Context, keys: Set<String>, edit: (TrayRow) -> TrayRow) {
        val user = owner ?: return
        show(user) { rows -> rows.map { if (it.key in keys) edit(it) else it } }
        AppScope.io.launch { store(context, user) }
    }

    fun remove(context: Context, keys: Set<String>) {
        val user = owner ?: return
        val gone = state.value.filter { it.key in keys }.mapNotNull { it.path }
        show(user) { rows -> rows.filterNot { it.key in keys } }
        AppScope.io.launch {
            store(context, user)
            gone.forEach { File(it).delete() }
        }
    }

    fun add(context: Context, uris: List<Uri>, language: String = SpokenLanguages.AUTO) {
        if (uris.isEmpty()) return
        val app = context.applicationContext
        busy.update { it + 1 }
        AppScope.io.launch {
            open(app)
            val user = owner
            if (user == null) {
                busy.update { it - 1 }
                return@launch
            }
            said.value = null
            sounds.value = null
            val plain = mutableListOf<Pair<String, Uri>>()
            val archives = mutableListOf<Pair<List<TrayRow>, ArchiveSource>>()
            try {
                for (uri in uris) {
                    val name = fileNameOf(app, uri) ?: "Recording"
                    val type = attempt { app.contentResolver.getType(uri) }.getOrNull()
                    if (ArchiveRules.isArchive(name, type)) {
                        attempt {
                            val source = ArchiveSource(app, uri, folder(app, user))
                            attempt { Archives.list(source) }.onFailure { source.close() }.getOrThrow() to source
                        }.onSuccess { (files, source) ->
                            if (files.isEmpty()) say(emptyLine(name))
                            val rows = files.map { TrayRules.row(it.name, it.size, null, archived = true, language = language) }
                            change(app, user) { it + rows }
                            archives += rows to source
                        }.onFailure { say("$name: ${reasonOf(it)}") }
                    } else {
                        val row = TrayRules.row(name, fileSizeOf(app, uri), type, archived = false, language = language)
                        change(app, user) { it + row }
                        if (row.refused == null) plain += row.key to uri
                    }
                }
            } finally {
                busy.update { it - 1 }
            }
            copying.withLock {
                plain.forEach { (key, uri) -> keep(app, user, key, uri) }
                archives.forEach { (rows, source) -> source.use { unpack(app, user, rows, it) } }
            }
        }
    }

    private fun say(line: String) = said.update { TrayRules.lines(it, line) }

    private fun emptyLine(name: String) = "$name: ${TrayRules.EMPTY_ARCHIVE}"

    private fun reasonOf(failure: Throwable): String =
        if (failure is ArchiveProblem || failure is PhoneTooFull) failure.message.orEmpty() else TrayRules.NOT_OPENED

    private fun present(user: String, key: String): TrayRow? =
        state.value.takeIf { owner == user }?.firstOrNull { it.key == key && it.refused == null }

    private fun staged(context: Context, user: String, name: String): File {
        val ending = name.substringAfterLast('.', "").filter { it.isLetterOrDigit() }.take(8).lowercase()
        return File(folder(context, user), UUID.randomUUID().toString() + if (ending.isEmpty()) "" else ".$ending")
    }

    private fun refuse(context: Context, user: String, key: String, reason: String) =
        change(context, user) { rows -> rows.map { if (it.key == key) it.copy(refused = reason, ticked = false, path = null) else it } }

    private suspend fun keep(context: Context, user: String, key: String, uri: Uri) {
        val row = present(user, key) ?: return
        val target = staged(context, user, row.name)
        attempt {
            if (row.soundOnly) {
                takeSound(context, user, row) { extractor -> extractor.setDataSource(context, uri, null) }
                return
            }
            OutboxUploads.requireRoom(context, row.size ?: 0)
            val digest = MessageDigest.getInstance("SHA-256")
            val input = context.contentResolver.openInputStream(uri) ?: throw FileNotFoundException()
            DigestInputStream(input, digest).use { from -> target.outputStream().use { from.copyTo(it, 256 * 1024) } }
            digest.digest().joinToString("") { "%02x".format(it) }
        }.onSuccess { sha -> settle(context, user, row, target, sha) }
            .onFailure {
                target.delete()
                refuse(context, user, key, reasonOf(it))
            }
    }

    private suspend fun unpack(context: Context, user: String, rows: List<TrayRow>, source: ArchiveSource) {
        val files = HashMap<Int, File>()
        val kept = ArrayDeque<Triple<TrayRow, File, String>>()
        attempt {
            OutboxUploads.requireRoom(context, rows.filter { present(user, it.key) != null }.sumOf { it.size ?: 0 })
            Archives.extract(
                source,
                target = { index -> rows.getOrNull(index)?.let { present(user, it.key) }?.let { row -> staged(context, user, row.name).also { files[index] = it } } },
                done = { index, sha ->
                    val file = files.remove(index)
                    if (file != null) {
                        kept += Triple(rows[index], file, sha)
                        hold(context, user, rows[index].key, file, sha)
                    }
                },
            )
        }.onFailure { failure ->
            files.values.forEach { it.delete() }
            val done = kept.map { it.first.key }.toSet()
            rows.filter { it.key !in done && present(user, it.key) != null }.forEach { refuse(context, user, it.key, reasonOf(failure)) }
        }
        kept.forEach { (row, file, sha) -> settle(context, user, row, file, sha) }
    }

    private fun hold(context: Context, user: String, key: String, file: File, sha: String) =
        change(context, user) { rows -> rows.map { if (it.key == key) it.copy(path = file.absolutePath, size = file.length(), sha256 = sha) else it } }

    private suspend fun settle(context: Context, user: String, row: TrayRow, file: File, sha: String) {
        if (present(user, row.key) == null) {
            file.delete()
            return
        }
        val size = file.length()
        val sized = row.copy(size = size)
        val refused = TrayRules.refusal(row.name, size, row.type, archived = false)
        if (refused != null) {
            file.delete()
            refuse(context, user, row.key, refused)
            return
        }
        if (sized.soundOnly) {
            try {
                takeSound(context, user, sized) { it.setDataSource(file.absolutePath) }
            } finally {
                file.delete()
            }
            return
        }
        hold(context, user, row.key, file, sha)
        check(context, user, row.key, sha)
    }

    private suspend fun takeSound(context: Context, user: String, row: TrayRow, source: (android.media.MediaExtractor) -> Unit) {
        val target = staged(context, user, "sound.m4a")
        val sound = attempt { Remuxer.remux(target, source) }.getOrNull()
        val reason = when {
            sound == null || sound.sizeBytes == 0L -> TrayRules.SOUND_STAYS
            sound.sizeBytes > TrayRules.MAX_BYTES -> TrayRules.SOUND_TOO_LARGE
            else -> null
        }
        if (sound == null || reason != null) {
            target.delete()
            refuse(context, user, row.key, reason ?: TrayRules.SOUND_STAYS)
            return
        }
        change(context, user) { rows ->
            rows.map {
                if (it.key == row.key) {
                    it.copy(
                        name = "${row.name.substringBeforeLast('.')}.m4a",
                        type = "audio/mp4",
                        path = target.absolutePath,
                        size = sound.sizeBytes,
                        sha256 = sound.sha256,
                        soundTaken = true,
                    )
                } else {
                    it
                }
            }
        }
        check(context, user, row.key, sound.sha256)
    }

    private suspend fun check(context: Context, user: String, key: String, sha: String) {
        val here = if (ConnectivityObserver.isOnline(context)) {
            attempt { RecordingsPortal.api(context).check(CheckBody(listOf(sha))).items[sha] }.getOrNull()
        } else {
            null
        }
        val waiting = waiting(context)
        change(context, user) { TrayRules.checked(it, key, here, waiting) }
    }

    private suspend fun waiting(context: Context): Map<String, String> =
        OfflineOutbox.all(context).flatMap { it.media }.filter { it.recording }.mapNotNull { media -> media.checksum?.let { it to media.originalFilename } }.toMap()

    fun send(context: Context) {
        val app = context.applicationContext
        val user = owner ?: return
        val keys = state.value.filter { it.chosen && it.ready }.map { it.key }
        busy.update { it + 1 }
        AppScope.io.launch {
            try {
                sending.withLock {
                    for (key in keys) {
                        val row = present(user, key)?.takeIf { it.chosen && it.ready } ?: continue
                        attempt { queue(app, row) }
                            .onSuccess {
                                if (row.soundTaken) sounds.update { TrayRules.lines(it, TrayRules.soundSent(row.name)) }
                                change(app, user) { rows -> rows.filterNot { it.key == key } }
                            }
                            .onFailure { say("${row.name}: ${reasonOf(it)}") }
                    }
                }
            } finally {
                busy.update { it - 1 }
                OutboxUploads.start(app)
            }
        }
    }

    private suspend fun queue(context: Context, row: TrayRow) {
        val path = row.path ?: return
        val staged = File(path)
        val _ = staged.setLastModified(System.currentTimeMillis())
        val file = OfflineOutbox.adopt(context, staged)
        if (OfflineOutbox.all(context).any { entry -> entry.media.any { it.localPath == file.absolutePath } }) return
        RecordingsPortal.queue(
            context,
            PendingMedia(
                localPath = file.absolutePath,
                originalFilename = row.name,
                mimeType = row.type,
                mediaType = UploadTranscribe.kindOf(row.type) ?: UploadTranscribe.AUDIO,
                processing = listOf(UploadTranscribe.TRANSCRIPTION),
                linkedType = "",
                spokenLanguage = row.language,
                recording = true,
                isPrivate = row.isPrivate,
                checksum = row.sha256,
            ),
        )
    }
}

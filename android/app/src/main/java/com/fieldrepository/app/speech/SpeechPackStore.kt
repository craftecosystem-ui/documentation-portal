package com.fieldrepository.app.speech

import com.fieldrepository.app.data.attempt
import java.io.File
import java.io.FileOutputStream
import java.security.MessageDigest
import java.util.zip.GZIPInputStream

class SpeechPackProblem(message: String, val forThisAccount: Boolean = false) : Exception(message)

const val SPEECH_PACK_WRONG_FILE: String =
    "What arrived was not the expected file, so nothing was installed. Try again; if it happens twice, tell your admin."

private const val COPY_BUFFER = 64 * 1024

const val SPEECH_STORAGE_MARGIN_BYTES: Long = 256L * 1024L * 1024L

class SpeechPackStore(private val root: File) {
    private val incoming = File(root, "incoming")

    fun folder(pack: SpeechPack): File = File(root, pack.id)

    fun part(pack: SpeechPack, file: SpeechPackFile): File = File(incoming, "${pack.id}-${file.packedName}.part")

    fun keptBytes(pack: SpeechPack): Long = pack.files.sumOf { part(pack, it).length() }

    private fun wish(pack: SpeechPack): File = File(incoming, "${pack.id}-wanted")

    fun wanted(pack: SpeechPack): Boolean = wish(pack).isFile

    fun want(pack: SpeechPack, wanted: Boolean) {
        val _ = attempt { if (wanted) wish(pack).createNewFile() else wish(pack).delete() }
    }

    fun prepare(pack: SpeechPack) {
        val ready = (incoming.isDirectory || incoming.mkdirs()) && (folder(pack).isDirectory || folder(pack).mkdirs())
        if (!ready) throw SpeechPackProblem("This phone could not make room for the pack.")
    }

    fun spaceProblem(pack: SpeechPack, freeBytes: Long = root.parentFile?.usableSpace ?: 0L): String? {
        val needed = (pack.packedBytes - keptBytes(pack)).coerceAtLeast(0L) + pack.bytes + SPEECH_STORAGE_MARGIN_BYTES
        return if (freeBytes >= needed) {
            null
        } else {
            "Not enough room: about ${speechSize(needed)} must be free, and this phone has ${speechSize(freeBytes)}."
        }
    }

    fun installed(pack: SpeechPack, onHashed: (Long) -> Unit = {}): Boolean {
        var before = 0L
        return pack.files.all { file ->
            val onDisk = File(folder(pack), file.name)
            val good = onDisk.length() == file.bytes &&
                speechSha256(onDisk) { onHashed(before + it) } == file.sha256
            before += file.bytes
            good
        }
    }

    fun unpack(pack: SpeechPack, onUnpacked: (Long) -> Unit = {}) {
        var before = 0L
        pack.files.forEach { file ->
            val packed = part(pack, file)
            if (speechSha256(packed) != file.packedSha256) {
                val _ = attempt { packed.delete() }
                throw SpeechPackProblem(SPEECH_PACK_WRONG_FILE)
            }
            speechUnpack(packed, File(folder(pack), file.name), file.bytes) { onUnpacked(before + it) }
            before += file.bytes
        }
        if (!installed(pack)) {
            remove(pack)
            throw SpeechPackProblem(SPEECH_PACK_WRONG_FILE)
        }
        dropParts(pack)
    }

    fun dropParts(pack: SpeechPack) {
        pack.files.forEach { file -> val _ = attempt { part(pack, file).delete() } }
    }

    fun remove(pack: SpeechPack) {
        val _ = attempt { folder(pack).deleteRecursively() }
    }

    fun removeAllBut(offered: List<SpeechPack>) {
        val kept = offered.map { it.id }
        root.listFiles().orEmpty()
            .filter { it.isDirectory && it != incoming && it.name !in kept }
            .forEach { old -> val _ = attempt { old.deleteRecursively() } }
        incoming.listFiles().orEmpty()
            .filter { part -> kept.none { part.name.startsWith("$it-") } }
            .forEach { old -> val _ = attempt { old.delete() } }
    }
}

internal fun speechSha256(file: File, onRead: (Long) -> Unit = {}): String? = attempt {
    val digest = MessageDigest.getInstance("SHA-256")
    var total = 0L
    file.inputStream().use { input ->
        val buffer = ByteArray(COPY_BUFFER)
        while (true) {
            val read = input.read(buffer)
            if (read < 0) break
            digest.update(buffer, 0, read)
            total += read
            onRead(total)
        }
    }
    digest.digest().joinToString("") { "%02x".format(it) }
}.getOrNull()

internal fun speechUnpack(packed: File, target: File, expectedBytes: Long, onWritten: (Long) -> Unit = {}) {
    var written = 0L
    GZIPInputStream(packed.inputStream().buffered()).use { input ->
        FileOutputStream(target).use { output ->
            val buffer = ByteArray(COPY_BUFFER)
            while (true) {
                val read = input.read(buffer)
                if (read < 0) break
                written += read
                if (written > expectedBytes) throw SpeechPackProblem(SPEECH_PACK_WRONG_FILE)
                output.write(buffer, 0, read)
                onWritten(written)
            }
            output.fd.sync()
        }
    }
    if (written != expectedBytes) throw SpeechPackProblem(SPEECH_PACK_WRONG_FILE)
}

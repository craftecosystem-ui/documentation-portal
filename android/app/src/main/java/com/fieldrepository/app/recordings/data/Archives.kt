package com.fieldrepository.app.recordings.data

import android.content.Context
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.system.ErrnoException
import android.system.Os
import android.system.OsConstants
import com.fieldrepository.app.data.OutboxUploads
import com.fieldrepository.app.data.attempt
import com.fieldrepository.app.data.fileSizeOf
import com.fieldrepository.app.data.plainFileName
import java.io.Closeable
import java.io.File
import java.io.FileNotFoundException
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.charset.CharacterCodingException
import java.nio.charset.Charset
import java.security.MessageDigest
import me.zhanghai.android.libarchive.Archive
import me.zhanghai.android.libarchive.ArchiveEntry
import me.zhanghai.android.libarchive.ArchiveException

class ArchiveProblem(message: String) : IOException(message)

data class ArchivedFile(val name: String, val size: Long?)

object ArchiveRules {
    const val MAX_ENTRIES = 2_000
    const val MAX_BYTES = 20L * 1024 * 1024 * 1024
    private const val MAX_RATIO = 200L
    private const val SMALL_BYTES = 64L * 1024 * 1024

    const val DAMAGED = "This archive is damaged or unfinished. Ask for it again, or unpack it and add the files."
    const val LOCKED = "This archive has a password. Unpack it on your device, then add the files."
    const val TOO_MANY = "This archive holds more than 2,000 files. Split it into smaller ones."
    const val TOO_LARGE = "This archive is too large once unpacked. Split it into smaller ones."

    private val ENDING = Regex("\\.(zip|tar|tar\\.gz|tgz|7z|rar)$", RegexOption.IGNORE_CASE)
    private val TYPES = setOf(
        "application/zip", "application/x-zip-compressed", "application/x-7z-compressed", "application/x-tar", "application/gzip",
        "application/x-gzip", "application/x-compressed-tar", "application/vnd.rar", "application/x-rar-compressed", "application/rar",
    )
    private val MAC_FOLDER = Regex("(^|/)__MACOSX/")

    fun isArchive(name: String, type: String? = null): Boolean = ENDING.containsMatchIn(name) || type?.lowercase() in TYPES

    fun hidden(path: String): Boolean {
        val name = plainFileName(path)
        return name.isEmpty() || name == "." || name == ".." || name.startsWith("._") || name == ".DS_Store" || name == "Thumbs.db" ||
            MAC_FOLDER.containsMatchIn(path.replace('\\', '/'))
    }

    fun room(packed: Long): Long = (packed.coerceIn(0, MAX_BYTES) * MAX_RATIO).coerceIn(SMALL_BYTES, MAX_BYTES)

    class Limits(packed: Long) {
        private val room = room(packed)
        private var entries = 0
        private var bytes = 0L

        fun entry() {
            entries += 1
            if (entries > MAX_ENTRIES) throw ArchiveProblem(TOO_MANY)
        }

        fun unpacked(size: Long) {
            if (size < 0) throw ArchiveProblem(DAMAGED)
            if (size > room - bytes) throw ArchiveProblem(TOO_LARGE)
            bytes += size
        }
    }
}

class ArchiveSource(private val context: Context, private val uri: Uri, folder: File) : Closeable {
    private val copy: File?
    val size: Long

    init {
        val length = context.contentResolver.openFileDescriptor(uri, "r")?.use { seekableLength(it) }
        if (length != null) {
            copy = null
            size = length
        } else {
            val kept = File(folder, "archive-${java.util.UUID.randomUUID()}")
            try {
                OutboxUploads.requireRoom(context, fileSizeOf(context, uri) ?: 0)
                val input = context.contentResolver.openInputStream(uri) ?: throw FileNotFoundException()
                input.use { from -> kept.outputStream().use { from.copyTo(it, 256 * 1024) } }
            } catch (failure: Exception) {
                kept.delete()
                throw failure
            }
            copy = kept
            size = kept.length()
        }
    }

    fun open(): ParcelFileDescriptor =
        copy?.let { ParcelFileDescriptor.open(it, ParcelFileDescriptor.MODE_READ_ONLY) }
            ?: context.contentResolver.openFileDescriptor(uri, "r") ?: throw FileNotFoundException()

    override fun close() {
        copy?.delete()
    }

    private fun seekableLength(descriptor: ParcelFileDescriptor): Long? = try {
        val end = Os.lseek(descriptor.fileDescriptor, 0, OsConstants.SEEK_END)
        Os.lseek(descriptor.fileDescriptor, 0, OsConstants.SEEK_SET)
        end.takeIf { it > 0 }
    } catch (_: ErrnoException) {
        null
    }
}

object Archives {
    private const val BUFFER = 256 * 1024

    fun list(source: ArchiveSource): List<ArchivedFile> {
        val limits = ArchiveRules.Limits(source.size)
        val found = mutableListOf<ArchivedFile>()
        walk(source) { archive, entry, name ->
            limits.entry()
            val size = if (ArchiveEntry.sizeIsSet(entry)) ArchiveEntry.size(entry) else null
            if (size != null) limits.unpacked(size)
            found += ArchivedFile(name, size)
            Archive.readDataSkip(archive)
        }
        return found
    }

    fun extract(source: ArchiveSource, target: (Int) -> File?, done: (Int, String) -> Unit) {
        val limits = ArchiveRules.Limits(source.size)
        val buffer = ByteBuffer.allocateDirect(BUFFER)
        var index = -1
        walk(source) { archive, _, _ ->
            limits.entry()
            index += 1
            val file = target(index)
            if (file == null) {
                Archive.readDataSkip(archive)
                return@walk
            }
            val digest = MessageDigest.getInstance("SHA-256")
            file.outputStream().channel.use { out ->
                while (true) {
                    buffer.clear()
                    Archive.readData(archive, buffer)
                    buffer.flip()
                    if (!buffer.hasRemaining()) break
                    limits.unpacked(buffer.remaining().toLong())
                    digest.update(buffer.duplicate())
                    while (buffer.hasRemaining()) out.write(buffer)
                }
            }
            done(index, digest.digest().joinToString("") { "%02x".format(it) })
        }
    }

    private fun walk(source: ArchiveSource, each: (archive: Long, entry: Long, name: String) -> Unit) {
        source.open().use { descriptor ->
            val archive = Archive.readNew()
            val entry = ArchiveEntry.new1()
            try {
                Archive.setCharset(archive, "UTF-8".toByteArray())
                Archive.readSupportFilterNone(archive)
                Archive.readSupportFilterGzip(archive)
                Archive.readSupportFormatZip(archive)
                Archive.readSupportFormat7zip(archive)
                Archive.readSupportFormatRar(archive)
                Archive.readSupportFormatRar5(archive)
                Archive.readSupportFormatTar(archive)
                Archive.readSupportFormatGnutar(archive)
                Archive.readOpenFd(archive, descriptor.fd, 64L * 1024)
                while (next(archive, entry)) {
                    if (ArchiveEntry.filetype(entry) != ArchiveEntry.AE_IFREG) continue
                    val path = pathOf(entry)
                    if (ArchiveRules.hidden(path)) continue
                    if (ArchiveEntry.isEncrypted(entry)) throw ArchiveProblem(ArchiveRules.LOCKED)
                    each(archive, entry, plainFileName(path))
                }
            } catch (failure: ArchiveException) {
                val locked = Archive.readHasEncryptedEntries(archive) > 0 || failure.message.orEmpty().contains("encrypt", ignoreCase = true) ||
                    failure.message.orEmpty().contains("passphrase", ignoreCase = true)
                throw ArchiveProblem(if (locked) ArchiveRules.LOCKED else ArchiveRules.DAMAGED)
            } finally {
                ArchiveEntry.free(entry)
                val _ = attempt { Archive.free(archive) }
            }
        }
    }

    private fun next(archive: Long, entry: Long): Boolean = try {
        Archive.readNextHeader2(archive, entry) != 0L
    } catch (warning: ArchiveException) {
        if (warning.code != Archive.ERRNO_WARN) throw warning
        true
    }

    private fun pathOf(entry: Long): String =
        ArchiveEntry.pathnameUtf8(entry) ?: ArchiveEntry.pathname(entry)?.let(::decoded).orEmpty()

    internal fun decoded(name: ByteArray): String = try {
        Charsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(name)).toString()
    } catch (_: CharacterCodingException) {
        String(name, if (Charset.isSupported("IBM866")) Charset.forName("IBM866") else Charsets.ISO_8859_1)
    }
}

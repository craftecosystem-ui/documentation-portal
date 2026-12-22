package com.fieldrepository.app.archive.data

import com.fieldrepository.app.data.attempt
import java.io.File
import java.io.FileOutputStream
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.KSerializer
import kotlinx.serialization.json.Json

internal class ArchiveStore(
    private val root: File,
    private val account: () -> String?,
) {
    private val mutex = Mutex()
    private val json = Json {
        ignoreUnknownKeys = true
        explicitNulls = false
        coerceInputValues = true
        encodeDefaults = true
    }

    suspend fun answer(id: String): ArchiveAnswer? = locked { dir ->
        read(File(dir, answerName(id)), ArchiveAnswer.serializer())
    }

    suspend fun keep(answer: ArchiveAnswer) {
        if (answer.id.isBlank()) return
        locked { dir ->
            write(File(dir, answerName(answer.id)), ArchiveAnswer.serializer(), answer)
            prune(dir)
        }
    }

    suspend fun page(scopeKind: String?, scopeId: String?): ArchiveAnswerPage? = locked { dir ->
        read(File(dir, pageName(scopeKind, scopeId)), ArchiveAnswerPage.serializer())
    }

    suspend fun keepPage(scopeKind: String?, scopeId: String?, page: ArchiveAnswerPage, appended: Boolean) {
        locked { dir ->
            val file = File(dir, pageName(scopeKind, scopeId))
            val before = if (appended) read(file, ArchiveAnswerPage.serializer()) else null
            val merged = before?.let {
                page.copy(items = (it.items + page.items).distinctBy { item -> item.id })
            } ?: page
            write(file, ArchiveAnswerPage.serializer(), merged)
        }
    }

    suspend fun forget(id: String) {
        locked { dir ->
            File(dir, answerName(id)).delete()
            dir.listFiles().orEmpty().filter { it.name.startsWith(PAGE_PREFIX) && it.name.endsWith(JSON_SUFFIX) }.forEach { file ->
                val page = read(file, ArchiveAnswerPage.serializer()) ?: return@forEach
                if (page.items.any { it.id == id }) {
                    write(
                        file,
                        ArchiveAnswerPage.serializer(),
                        page.copy(items = page.items.filterNot { it.id == id }, total = (page.total - 1).coerceAtLeast(0)),
                    )
                }
            }
        }
    }

    private suspend fun <T> locked(block: (File) -> T?): T? = withContext(Dispatchers.IO) {
        mutex.withLock {
            val key = account()?.let { safe(it) }?.takeIf { it.isNotEmpty() } ?: return@withLock null
            val dir = File(root, key)
            if (!dir.isDirectory && !dir.mkdirs()) return@withLock null
            attempt { block(dir) }.getOrNull()
        }
    }

    private fun <T> read(file: File, serializer: KSerializer<T>): T? {
        if (!file.isFile) return null
        return attempt { json.decodeFromString(serializer, file.readText()) }.getOrNull()
    }

    private fun <T> write(file: File, serializer: KSerializer<T>, value: T) {
        val staged = File(file.parentFile, file.name + STAGED_SUFFIX)
        FileOutputStream(staged).use { out ->
            out.write(json.encodeToString(serializer, value).toByteArray(Charsets.UTF_8))
            out.fd.sync()
        }
        Files.move(staged.toPath(), file.toPath(), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE)
    }

    private fun prune(dir: File) {
        val answers = dir.listFiles().orEmpty().filter { it.name.startsWith(ANSWER_PREFIX) && it.name.endsWith(JSON_SUFFIX) }
        if (answers.size <= MAX_ANSWERS) return
        answers.sortedBy { it.lastModified() }.take(answers.size - MAX_ANSWERS).forEach { it.delete() }
    }

    private fun answerName(id: String): String = ANSWER_PREFIX + safe(id) + JSON_SUFFIX

    private fun pageName(scopeKind: String?, scopeId: String?): String =
        PAGE_PREFIX + (scopeKind?.let { safe(it) } ?: HISTORY) + "-" + (scopeId?.let { safe(it) } ?: HISTORY) + JSON_SUFFIX

    private fun safe(value: String): String = value.filter { it.isLetterOrDigit() || it == '-' || it == '_' }.take(80)

    private companion object {
        const val ANSWER_PREFIX = "answer-"
        const val PAGE_PREFIX = "page-"
        const val HISTORY = "mine"
        const val JSON_SUFFIX = ".json"
        const val STAGED_SUFFIX = ".staged"
        const val MAX_ANSWERS = 200
    }
}

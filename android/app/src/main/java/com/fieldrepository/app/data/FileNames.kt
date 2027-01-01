package com.fieldrepository.app.data

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns

private val CONTROL_CHARACTERS = Regex("[\\u0000-\\u001f\\u007f\\u202a-\\u202e\\u2066-\\u2069]")

fun plainFileName(path: String): String =
    path.replace('\\', '/').trimEnd('/').substringAfterLast('/').replace(CONTROL_CHARACTERS, "").trim()

internal fun fileNameFromSegment(segment: String?): String? =
    segment?.substringAfterLast(':')?.let(::plainFileName)
        ?.takeIf { name -> name.isNotEmpty() && !name.all { it.isDigit() } }

fun fileNameOf(context: Context, uri: Uri): String? {
    val told = if (uri.scheme != "content") null else attempt {
        context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
            val index = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
            if (index >= 0 && cursor.moveToFirst()) cursor.getString(index) else null
        }
    }.getOrNull()
    return told?.let(::plainFileName)?.takeIf { it.isNotEmpty() } ?: fileNameFromSegment(uri.lastPathSegment)
}

fun fileSizeOf(context: Context, uri: Uri): Long? = attempt {
    context.contentResolver.query(uri, arrayOf(OpenableColumns.SIZE), null, null, null)?.use { cursor ->
        val index = cursor.getColumnIndex(OpenableColumns.SIZE)
        if (index >= 0 && cursor.moveToFirst() && !cursor.isNull(index)) cursor.getLong(index) else null
    } ?: context.contentResolver.openAssetFileDescriptor(uri, "r")?.use { it.length.takeIf { length -> length >= 0 } }
}.getOrNull()?.takeIf { it > 0 }

fun fileOpens(context: Context, uri: Uri): Boolean =
    attempt { context.contentResolver.openInputStream(uri)?.use { true } ?: false }.getOrDefault(false)

fun unopenedFilesSentence(names: List<String>): String =
    "${countNoun(names.size, "file")} couldn't be opened and ${if (names.size == 1) "stays" else "stay"} in the list: ${names.joinToString(", ")}"

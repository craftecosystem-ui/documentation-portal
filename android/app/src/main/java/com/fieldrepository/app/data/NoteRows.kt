package com.fieldrepository.app.data

private const val NOTE_SEPARATOR = "\n\n"

fun splitNotes(value: String?): List<String> =
    value?.split(Regex("\\n\\s*\\n"))?.map { it.trim() }?.filter { it.isNotEmpty() } ?: emptyList()

fun joinNotes(items: List<String>): String =
    items.map { it.trim() }.filter { it.isNotEmpty() }.joinToString(NOTE_SEPARATOR)

fun noteRowsFor(rows: List<String>, value: String): List<String> =
    if (rows.isNotEmpty() && joinNotes(rows) == value) rows else splitNotes(value).ifEmpty { listOf("") }

package com.fieldrepository.app.archive.data

import com.fieldrepository.app.data.attempt
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.OffsetDateTime
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.Locale

object ArchiveText {
    private val DAY: DateTimeFormatter = DateTimeFormatter.ofPattern("d MMM yyyy", Locale.ENGLISH)

    fun day(iso: String?): String? {
        if (iso.isNullOrBlank()) return null
        if (iso.length == 10) return attempt { DAY.format(LocalDate.parse(iso)) }.getOrNull()
        val instant = attempt { OffsetDateTime.parse(iso).toInstant() }.getOrNull()
            ?: attempt { LocalDateTime.parse(iso).toInstant(ZoneOffset.UTC) }.getOrNull()
            ?: return null
        return DAY.format(instant.atZone(ZoneId.systemDefault()))
    }

    fun clock(ms: Long): String {
        val seconds = (ms.coerceAtLeast(0L) / 1000L)
        val hours = seconds / 3600L
        val minutes = (seconds % 3600L) / 60L
        val rest = seconds % 60L
        return if (hours > 0) "%d:%02d:%02d".format(Locale.ENGLISH, hours, minutes, rest)
        else "%d:%02d".format(Locale.ENGLISH, minutes, rest)
    }

    fun meta(answer: ArchiveAnswer): String =
        listOfNotNull(
            answer.scope.label?.takeIf { it.isNotBlank() },
            answer.askedBy?.name?.takeIf { !answer.mine && it.isNotBlank() },
            day(answer.askedAt),
        ).joinToString(" · ")
}

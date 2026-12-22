package com.fieldrepository.app.fieldvisitreport.ui

import com.fieldrepository.app.data.attempt
import com.fieldrepository.app.fieldvisitreport.data.CoverageSection
import com.fieldrepository.app.fieldvisitreport.data.FieldVisitReport
import com.fieldrepository.app.fieldvisitreport.data.FollowUpItem
import com.fieldrepository.app.fieldvisitreport.data.ReportConsent
import com.fieldrepository.app.fieldvisitreport.data.ReportFormat
import com.fieldrepository.app.fieldvisitreport.data.ReportStatus
import com.fieldrepository.app.fieldvisitreport.data.ReportWorkshop
import java.time.OffsetDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

object ReportCopy {
    private val STAMP: DateTimeFormatter = DateTimeFormatter.ofPattern("d MMM yyyy, h:mm a", Locale.ENGLISH)

    const val TITLE = "Field-visit report"
    const val OPEN = "Field-visit report"
    const val MAKE = "Make report"
    const val MAKING = "Making…"
    const val MAKE_AGAIN = "Make it again"
    const val QUEUED = "Waiting to start…"
    const val BUILDING = "Building the report…"
    const val STILL_WORKING = "Still working. Check back in a minute."
    const val CHECK_AGAIN = "Check again"
    const val FAILED = "Couldn't make the report."
    const val MAKE_FAILED = "Couldn't start the report. Try again."
    const val OFFLINE = "Making a report needs a connection."
    const val FILE_OFFLINE = "Downloading needs a connection."
    const val FILE_FAILED = "Couldn't download the report. Try again."
    const val NO_VIEWER = "No app on this phone opens this kind of file."
    const val LIST_FAILED = "Couldn't load reports."
    const val DETAIL_FAILED = "Couldn't load the summaries."
    const val TRY_AGAIN = "Try again"
    const val EMPTY = "No reports yet."
    const val GONE = "This report is no longer available."
    const val GONE_BODY = "Choose another report from the list."
    const val ALL_REPORTS = "Show all reports"
    const val DESCRIPTION = "Who was interviewed, what each section covered, and what is left to follow up."
    const val ATTEMPTS = "Reports"
    const val SHOW_MORE = "Show more"
    const val LOAD_MORE_FAILED = "Couldn't load more. Try again."
    const val LOADING = "Loading…"
    const val READY = "Ready"
    const val SHARE = "Share"
    const val SHARE_TITLE = "Share the report"
    const val VIEWING = "Viewing"
    const val GLANCE = "At a glance"
    const val PEOPLE = "Who was interviewed"
    const val COVERAGE = "Coverage"
    const val BY_INTERVIEW = "By interview"
    const val FINDINGS = "Findings by section"
    const val FOLLOW_UPS = "Outstanding follow-ups"
    const val CONSENT = "Consent"
    const val NOTHING_OUTSTANDING = "Nothing is outstanding."
    const val EVERYONE_CONSENTED = "Every interviewee has consent on file."
    const val NO_INTERVIEWS = "No interviews were recorded at this workshop."
    const val NO_QUESTIONNAIRE = "No questionnaire is linked to this workshop."
    const val NO_RECORDINGS = "No recordings were filed against this section."
    const val NOT_COVERED = "The recordings filed here don't cover this section."
    const val PENDING_SUMMARY = "Summary to follow. Make the report again to add it."
    const val INTERVIEWS = "Interviews"
    const val INTERVIEWEES = "Interviewees"
    const val SECTIONS_REACHED = "Sections reached"
    const val PHOTOS = "Photos"
    const val ANSWERED = "Answered"
    const val PARTLY = "Partly"
    const val NOT_ASKED = "Not asked"
    const val REFUSED = "Refused or withdrawn"
    const val UNASKED = "Not yet asked"

    fun consentLabel(state: String): String = when (state) {
        ReportConsent.GRANTED -> "On file"
        ReportConsent.REFUSED -> REFUSED
        else -> UNASKED
    }

    fun formatLabel(format: String): String = if (format == ReportFormat.DOCX) "Word" else "PDF"

    fun download(format: String): String = "Download ${formatLabel(format)}"

    fun by(name: String): String = "By $name"

    fun workshopLine(workshop: ReportWorkshop?): String =
        if (workshop == null) "" else listOf(workshop.dates, workshop.place, workshop.crafts.joinToString(", "))
            .filter { it.isNotBlank() }
            .joinToString(" · ")

    fun count(n: Int, one: String, many: String = "${one}s"): String =
        "${String.format(Locale.ENGLISH, "%,d", n)} ${if (n == 1) one else many}"

    fun withheld(n: Int): String = "${count(n, "recording")} held back by consent"

    fun filed(recordings: Int): String =
        if (recordings > 0) "${count(recordings, "recording")} filed against this section." else NO_RECORDINGS

    fun sectionLabel(code: String?, title: String): String {
        val c = code.orEmpty().trim()
        val t = title.trim()
        return if (c.isNotEmpty() && t.isNotEmpty()) "$c. $t" else t.ifEmpty { c }
    }

    fun followUpLine(item: FollowUpItem): String = when (item.kind) {
        "PARTIAL" -> "${item.answered} of ${item.total} questions answered"
        "NOT_ASKED" -> "Not asked yet"
        "DECISION" -> "A take is waiting for a decision"
        "REDO" -> "Marked to ask again"
        else -> "Marked for review"
    }

    fun coverageLine(section: CoverageSection): String = listOf(
        section.interviews to (if (section.interviews == 1) "interview" else "interviews"),
        section.answered to "answered",
        section.partial to "partly",
        section.skipped to "not asked",
        section.followUps to (if (section.followUps == 1) "follow-up" else "follow-ups"),
    ).filter { it.first > 0 }.joinToString(" · ") { "${it.first} ${it.second}" }.ifEmpty { NOT_ASKED }

    fun progressLine(report: FieldVisitReport): String {
        if (report.status == ReportStatus.QUEUED) return QUEUED
        val progress = report.progress ?: return BUILDING
        if (progress.total <= 0 || progress.done >= progress.total) return BUILDING
        return "Writing summaries · ${progress.done} of ${progress.total} sections"
    }

    fun sizeLine(report: FieldVisitReport): String = listOfNotNull(
        report.pageCount?.takeIf { it > 0 }?.let { count(it, "page") },
        report.fileSizeBytes?.takeIf { it > 0 }?.let { bytes ->
            val mb = bytes / (1024.0 * 1024.0)
            if (mb >= 1) String.format(Locale.ENGLISH, "%.1f MB", mb) else "${maxOf(1L, Math.round(bytes / 1024.0))} KB"
        },
    ).joinToString(" · ")

    fun madeAt(report: FieldVisitReport): String = report.createdAt?.let { iso ->
        attempt { STAMP.format(OffsetDateTime.parse(iso).atZoneSameInstant(ZoneId.systemDefault())) }.getOrNull()
    }.orEmpty()
}

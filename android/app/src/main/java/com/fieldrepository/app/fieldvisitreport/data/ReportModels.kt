package com.fieldrepository.app.fieldvisitreport.data

import com.fieldrepository.app.archive.data.ArchiveCitation
import kotlinx.serialization.Serializable

object ReportStatus {
    const val QUEUED = "QUEUED"
    const val RUNNING = "RUNNING"
    const val DONE = "DONE"
    const val FAILED = "FAILED"
}

object ReportConsent {
    const val GRANTED = "GRANTED"
    const val REFUSED = "REFUSED"
    const val NOT_ASKED = "NOT_ASKED"
}

object ReportCell {
    const val ANSWERED = "ANSWERED"
    const val PARTIAL = "PARTIAL"
}

object ReportFormat {
    const val PDF = "pdf"
    const val DOCX = "docx"

    fun mimeType(format: String): String = when (format) {
        DOCX -> "application/vnd.openxmlformats-officedocument.wordprocessingml.document"
        else -> "application/pdf"
    }
}

object ReportLimits {
    const val POLL_EVERY_MS = 3_000L
    const val POLL_FOR_MS = 300_000L
    const val POLL_FAILURES_MAX = 5
    const val POLL_BACKOFF_MAX_MS = 30_000L

    fun pollBackoff(failures: Int): Long =
        (POLL_EVERY_MS shl failures.coerceIn(0, 10)).coerceAtMost(POLL_BACKOFF_MAX_MS)
}

@Serializable
data class MakeReportBody(val clientKey: String? = null)

@Serializable
data class ReportPerson(val id: String? = null, val name: String? = null)

@Serializable
data class ReportProgress(val done: Int = 0, val total: Int = 0)

@Serializable
data class ReportSection(
    val sectionId: String = "",
    val code: String? = null,
    val title: String = "",
    val archiveAnswerId: String? = null,
    val covered: Boolean = false,
    val answer: String = "",
    val citations: List<ArchiveCitation> = emptyList(),
    val recordings: Int = 0,
    val withheld: Int = 0,
    val truncated: Boolean = false,
)

@Serializable
data class CoverageSection(
    val sectionId: String = "",
    val code: String? = null,
    val title: String = "",
    val interviews: Int = 0,
    val answered: Int = 0,
    val partial: Int = 0,
    val skipped: Int = 0,
    val followUps: Int = 0,
    val recordings: Int = 0,
    val withheld: Int = 0,
)

@Serializable
data class CoverageCell(
    val sectionId: String = "",
    val answered: Int = 0,
    val total: Int = 0,
    val state: String = "",
)

@Serializable
data class CoverageInterview(
    val id: String = "",
    val title: String = "",
    val date: String = "",
    val artisanIds: List<String> = emptyList(),
    val cells: List<CoverageCell> = emptyList(),
)

@Serializable
data class Interviewee(
    val artisanId: String = "",
    val name: String = "",
    val localName: String = "",
    val place: String = "",
    val craft: String = "",
    val consent: String = ReportConsent.NOT_ASKED,
    val photo: Boolean = false,
)

@Serializable
data class FollowUpItem(
    val sectionId: String = "",
    val code: String? = null,
    val title: String = "",
    val kind: String = "",
    val answered: Int = 0,
    val total: Int = 0,
)

@Serializable
data class FollowUp(
    val artisanId: String = "",
    val name: String = "",
    val items: List<FollowUpItem> = emptyList(),
)

@Serializable
data class ConsentTally(
    val refused: Int = 0,
    val notAsked: Int = 0,
    val withheldRecordings: Int = 0,
)

@Serializable
data class ReportWorkshop(
    val title: String = "",
    val dates: String = "",
    val place: String = "",
    val crafts: List<String> = emptyList(),
)

@Serializable
data class ReportCoverage(
    val workshop: ReportWorkshop? = null,
    val sections: List<CoverageSection> = emptyList(),
    val interviews: List<CoverageInterview> = emptyList(),
    val interviewees: List<Interviewee> = emptyList(),
    val followUps: List<FollowUp> = emptyList(),
    val consents: ConsentTally = ConsentTally(),
    val photos: Int = 0,
    val summariesPending: Boolean = false,
)

@Serializable
data class FieldVisitReport(
    val id: String = "",
    val workshopId: String = "",
    val status: String = ReportStatus.QUEUED,
    val fileName: String? = null,
    val fileSizeBytes: Long? = null,
    val pageCount: Int? = null,
    val warnings: List<String> = emptyList(),
    val coverage: ReportCoverage? = null,
    val requestedBy: ReportPerson? = null,
    val createdAt: String? = null,
    val finishedAt: String? = null,
    val error: String? = null,
    val formats: List<String> = emptyList(),
    val progress: ReportProgress? = null,
    val sections: List<ReportSection> = emptyList(),
) {
    val pending: Boolean get() = status == ReportStatus.QUEUED || status == ReportStatus.RUNNING
    val done: Boolean get() = status == ReportStatus.DONE
    val failed: Boolean get() = status == ReportStatus.FAILED
}

@Serializable
data class ReportPage(
    val items: List<FieldVisitReport> = emptyList(),
    val nextCursor: String? = null,
    val canGenerate: Boolean = false,
)

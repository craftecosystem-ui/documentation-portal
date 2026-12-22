package com.fieldrepository.app.archive.data

import kotlinx.serialization.Serializable

object ArchiveScopeKind {
    const val WORKSHOP = "WORKSHOP"
    const val DESIGN_WORKSHOP = "DESIGN_WORKSHOP"
    const val CRAFT = "CRAFT"
    const val ARTISAN = "ARTISAN"
    const val INTERVIEWS = "INTERVIEWS"
    const val RECORDINGS = "RECORDINGS"
    const val ALL = "ALL"

    val ONE_RECORD: Set<String> = setOf(WORKSHOP, DESIGN_WORKSHOP, CRAFT, ARTISAN)
}

object ArchiveStatus {
    const val QUEUED = "QUEUED"
    const val RUNNING = "RUNNING"
    const val DONE = "DONE"
    const val FAILED = "FAILED"
}

object ArchiveLimits {
    const val QUESTION_MIN = 3
    const val QUESTION_MAX = 500
    const val MAX_IDS = 200
    const val PAGE = 20
    const val POLL_EVERY_MS = 3_000L
    const val POLL_FOR_MS = 300_000L
    const val POLL_BACKOFF_MAX_MS = 30_000L
    const val ASK_READ_SECONDS = 200L
    const val INTERVIEW_PAGE = 40
    const val SEARCH_DELAY_MS = 250L

    fun pollDelay(misses: Int): Long =
        if (misses <= 0) POLL_EVERY_MS
        else (POLL_EVERY_MS shl (misses - 1).coerceAtMost(4)).coerceAtMost(POLL_BACKOFF_MAX_MS)
}

@Serializable
data class ArchiveScope(
    val kind: String,
    val id: String? = null,
    val ids: List<String>? = null,
)

@Serializable
data class ArchiveAskBody(
    val scope: ArchiveScope,
    val question: String,
)

@Serializable
data class ArchiveShareBody(val shared: Boolean)

@Serializable
data class ArchiveScopeView(
    val kind: String = "",
    val id: String? = null,
    val ids: List<String> = emptyList(),
    val label: String? = null,
)

@Serializable
data class ArchiveRecording(
    val title: String? = null,
    val recorded: String? = null,
    val mediaType: String? = null,
)

@Serializable
data class ArchiveCitation(
    val mediaId: String = "",
    val turnId: String? = null,
    val startMs: Long = 0,
    val endMs: Long? = null,
    val quote: String = "",
    val openPath: String? = null,
    val recording: ArchiveRecording = ArchiveRecording(),
)

@Serializable
data class ArchivePerson(
    val id: String? = null,
    val name: String? = null,
)

@Serializable
data class ArchiveAnswer(
    val id: String = "",
    val status: String = ArchiveStatus.QUEUED,
    val sectionId: String? = null,
    val question: String = "",
    val covered: Boolean? = null,
    val answer: String? = null,
    val retrieval: String? = null,
    val shared: Boolean = false,
    val mine: Boolean = false,
    val error: String? = null,
    val scope: ArchiveScopeView = ArchiveScopeView(),
    val citations: List<ArchiveCitation> = emptyList(),
    val recordings: Int = 0,
    val passages: Int = 0,
    val withheld: Int = 0,
    val truncated: Boolean = false,
    val askedBy: ArchivePerson? = null,
    val askedAt: String? = null,
    val finishedAt: String? = null,
    val canShare: Boolean = false,
    val canDelete: Boolean = false,
) {
    val pending: Boolean get() = status == ArchiveStatus.QUEUED || status == ArchiveStatus.RUNNING
    val done: Boolean get() = status == ArchiveStatus.DONE
    val failed: Boolean get() = status == ArchiveStatus.FAILED
    val notCovered: Boolean get() = done && covered == false
}

@Serializable
data class ArchiveAnswerPage(
    val items: List<ArchiveAnswer> = emptyList(),
    val nextCursor: String? = null,
    val total: Int = 0,
)

data class ArchiveRead<T>(val value: T, val cached: Boolean)

class ArchiveOffline : Exception("offline")

class ArchiveStillWorking : Exception("still working")

package com.fieldrepository.app.recordings.data

import com.fieldrepository.app.data.attempt
import com.fieldrepository.app.data.countNoun
import com.fieldrepository.app.explorer.data.ExplorerItem
import com.fieldrepository.app.explorer.data.ExplorerJobKind
import com.fieldrepository.app.explorer.data.ExplorerPaths
import com.fieldrepository.app.explorer.data.ExplorerRequest
import com.fieldrepository.app.transcript.data.PipelineStatus
import com.fieldrepository.app.transcript.data.TranscriptUiText
import java.time.OffsetDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

enum class RecordingsShown(val wire: String, val label: String, val emptyTitle: String, val emptyBody: String) {
    MINE("mine", "My uploads", "No recordings yet", "Choose files above. Each one is saved and transcribed by itself."),
    ALL("all", "All uploads", "No recordings yet", "What anyone uploads here appears in this list, except private recordings."),
    SHARED("shared", "Shared with you", "Nothing shared with you", "Recordings people share with you appear here."),
    BIN("bin", "Bin", "The bin is empty", "Deleted recordings stay here for 30 days."),
}

enum class RecordingFile(val wire: String, val label: String) {
    AUDIO("audio", "The recording itself"),
    DOCX("docx", "Transcript, Word (.docx)"),
    PDF("pdf", "Transcript, PDF (.pdf)"),
    TXT("txt", "Transcript, plain text (.txt)"),
    MD("md", "Transcript, Markdown (.md)"),
    XLSX("xlsx", "Transcript, table (.xlsx)"),
    SRT("srt", "Subtitles (.srt)"),
    VTT("vtt", "Subtitles (.vtt)"),
}

object RecordingsText {
    const val AT_ONCE = 50

    fun selected(count: Int): String = if (count < AT_ONCE) "$count selected" else "$count recordings are selected, the most at one time."

    fun state(status: String): String = when (status) {
        PipelineStatus.NEEDS_ATTENTION -> "Failed"
        PipelineStatus.QUEUED, PipelineStatus.WAITING_FOR_CONSENT -> "Waiting"
        else -> TranscriptUiText.status(status)
    }

    fun filesFor(recordings: List<Recording>): List<RecordingFile> {
        val written = if (recordings.size == 1) setOf(PipelineStatus.READY) else setOf(PipelineStatus.READY, PipelineStatus.TRANSLATING)
        return if (recordings.any { it.transcript?.status in written }) RecordingFile.entries else listOf(RecordingFile.AUDIO)
    }

    fun linkable(recordings: List<Recording>): Boolean = recordings.all { it.mayChange && it.link == null }

    const val PATH = "/transcribe-recordings"
    const val TITLE = "Transcribe recordings"
    const val ABOUT = "For recordings that belong to no record. They appear nowhere else until you link them to one."
    const val NO_RIGHT = "Your account can't add recordings here. An administrator can turn on “Transcribe recordings” for you."

    val STATES = listOf("" to "Any status", "ready" to "Ready", "waiting" to "Waiting", "failed" to "Failed", "silent" to "No speech")

    private val WHEN = DateTimeFormatter.ofPattern("d MMM yyyy, HH:mm", Locale.UK)

    fun at(iso: String, zone: ZoneId = ZoneId.systemDefault()): String =
        attempt { OffsetDateTime.parse(iso).atZoneSameInstant(zone).format(WHEN) }.getOrDefault(iso)

    fun daysLeft(days: Int): String = "${countNoun(days, "day")} left"

    fun whatFor(count: Int): String = if (count == 1) "this recording" else countNoun(count, "recording")

    fun openedId(link: String?): String? =
        link?.substringBefore('?')?.takeIf { it.startsWith("$PATH/") }?.removePrefix("$PATH/")?.trim('/')?.takeIf { it.isNotEmpty() && '/' !in it }

    fun opensList(link: String?): Boolean = link?.substringBefore('?')?.trimEnd('/') == PATH

    fun linkNote(recordings: List<Recording>): String {
        val hidden = recordings.count { it.isPrivate }
        val one = recordings.size == 1
        if (hidden == 0) {
            return "Everyone who can see the record will then see ${if (one) "this recording and its transcript" else "these recordings and their transcripts"}."
        }
        val which = if (one) "This recording is" else "${countNoun(hidden, "recording")} ${if (hidden == 1) "is" else "are"}"
        return "$which private. Turn off Private first, then link."
    }

    fun whoSeesPrivate(recording: Recording, userId: String?): String =
        if (recording.uploader == null || recording.uploader.id == userId) {
            "Only you, the people you choose and the administrators see it."
        } else {
            "Only ${recording.uploader.shown}, the people they choose and the administrators see it."
        }

    fun privateQuestion(recording: Recording): String {
        val keep = recording.shares.filter { it.sharedBy?.id == recording.uploader?.id }.map { it.name ?: "Someone" }
        val lose = recording.shares.filter { it.sharedBy?.id != recording.uploader?.id }.map { it.name ?: "Someone" }
        val others = if (keep.isEmpty()) " and the administrators" else ", the administrators and ${keep.joinToString(", ")}"
        val first = "Only ${recording.uploader?.shown ?: "its uploader"}$others will see it."
        return if (lose.isEmpty()) first else "$first ${lose.joinToString(", ")} will no longer see it: someone else shared it with them."
    }

    fun deleteQuestion(recording: Recording, kind: String?): String {
        val where = recording.link?.let { " It is linked to ${(kind ?: "the record").lowercase()} “${it.name}” and disappears there too." }.orEmpty()
        return "It goes to the bin for 30 days, with its transcript.$where"
    }

    fun deleteForGoodQuestion(recording: Recording): String =
        "“${recording.title}” and its transcript are deleted now and can't be brought back."

    fun waitingReason(recording: Recording): String? = recording.transcript
        ?.takeIf { it.status == PipelineStatus.NEEDS_ATTENTION || PipelineStatus.working(it.status) || it.status == PipelineStatus.WAITING_FOR_CONSENT }
        ?.statusMessage?.trim()?.ifEmpty { null }

    fun downloaded(what: String): String = what.split(", ").joinToString(", ") { if (it == RecordingFile.AUDIO.wire) "recording" else it }
}

object RecordingDownloads {
    private const val ZIP = "application/zip"

    fun of(recordings: List<Recording>, files: List<RecordingFile>): ExplorerRequest {
        val one = recordings.singleOrNull()
        val file = files.singleOrNull()
        if (one == null || file == null) {
            val ids = recordings.joinToString(",") { it.id }
            val url = "${RecordingsText.PATH}/zip?ids=$ids&files=${files.joinToString(",") { it.wire }}"
            return request(one?.title ?: countNoun(recordings.size, "recording"), "Recordings.zip", ExplorerJobKind.REPORT, url, ZIP)
        }
        if (file == RecordingFile.AUDIO) {
            return request(one.title, one.originalFilename, ExplorerJobKind.FILE, "${RecordingsText.PATH}/${one.id}/file", bytes = one.sizeBytes)
        }
        return request(one.title, "${one.title}.${file.wire}", ExplorerJobKind.REPORT, "/transcripts/${one.id}/download?format=${file.wire}&track=both")
    }

    private fun request(
        title: String,
        fileName: String,
        kind: ExplorerJobKind,
        url: String,
        type: String = "application/octet-stream",
        bytes: Long? = null,
    ) = ExplorerRequest(
        title = title,
        fileName = fileName,
        kind = kind,
        items = listOf(ExplorerItem(path = "", url = ExplorerPaths.api(url), sizeBytes = bytes)),
        single = true,
        expectedBytes = bytes,
        mimeType = type,
    )
}

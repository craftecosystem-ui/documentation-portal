package com.fieldrepository.app.archive.ui

object ArchiveCopy {
    const val TITLE = "Ask the archive"
    const val FIELD = "Your question"
    const val ASK = "Ask"
    const val EMPTY = "No questions yet."
    const val QUEUED = "Finding the answer…"
    const val NOT_COVERED = "These recordings don't cover this."
    const val SHARE = "Share with people who can read these recordings"
    const val DELETE = "Delete"
    const val CONFIRM_DELETE = "Delete this answer?"
    const val CANCEL = "Cancel"
    const val TRUNCATED = "Answered from the closest passages"
    const val OFFLINE = "Asking needs a connection."
    const val SHOW_MORE = "Show more"
    const val SAVED_COPY = "Saved copy on this phone."
    const val FAILED = "This answer couldn't be finished."
    const val LIST_FAILED = "Couldn't load questions."
    const val ANSWER_FAILED = "Couldn't load this answer."
    const val ASK_FAILED = "Couldn't ask this question."
    const val SHARE_FAILED = "Couldn't change sharing."
    const val DELETE_FAILED = "Couldn't delete this answer."

    fun withheld(count: Int): String = if (count == 1) "1 recording held back by consent" else "$count recordings held back by consent"

    fun fromRecordings(count: Int): String = if (count == 1) "From 1 recording" else "From $count recordings"

    fun askAbout(label: String): String = "Ask about $label"
}

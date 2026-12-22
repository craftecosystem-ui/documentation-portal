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
    const val FAILED = "Couldn't answer. Ask again."
    const val LIST_FAILED = "Couldn't load questions."
    const val ANSWER_FAILED = "Couldn't load this answer."
    const val ASK_FAILED = "Couldn't ask. Try again."
    const val SHARE_FAILED = "Couldn't change sharing. Try again."
    const val DELETE_FAILED = "Couldn't delete. Try again."
    const val STILL_WORKING = "Still working. Check back in a minute."
    const val SCOPE = "Ask about"
    const val EVERYTHING = "Everything you can read"
    const val INTERVIEWS = "Chosen interviews"
    const val PICK_INTERVIEWS = "Choose interviews"
    const val NO_INTERVIEWS = "No interviews yet."
    const val INTERVIEW = "Interview"
    const val INTERVIEWS_FAILED = "Couldn't load interviews."
    const val TRY_AGAIN = "Try again"
    const val CHECK_AGAIN = "Check again"

    fun withheld(count: Int): String = if (count == 1) "1 recording held back by consent" else "$count recordings held back by consent"

    fun fromRecordings(count: Int): String = if (count == 1) "From 1 recording" else "From $count recordings"

    fun askAbout(label: String): String = "Ask about $label"

    fun interviewCap(count: Int): String = "Up to $count interviews"
}

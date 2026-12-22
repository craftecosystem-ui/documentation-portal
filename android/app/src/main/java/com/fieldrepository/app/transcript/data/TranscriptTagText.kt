package com.fieldrepository.app.transcript.data

object TranscriptTagText {
    const val tagPassage = "Tag passage"
    const val codebook = "Codebook"
    const val theme = "Theme"
    const val note = "Note"
    const val tag = "Tag"
    const val tagged = "Tagged"
    const val taggedHere = "Tagged here"
    const val suggested = "Suggested"
    const val transcriptChanged = "Transcript changed since this tag"
    const val remove = "Remove"
    const val showMore = "Show more"
    const val noThemes = "This codebook has no themes yet."
    const val nothingTagged = "Nothing tagged in this recording yet."
    const val tagFailed = "The passage could not be tagged."
    const val removeFailed = "The tag could not be removed."
    const val loadFailed = "The tags could not be loaded."
    const val themesFailed = "The themes could not be loaded."
    const val booksFailed = "The codebooks could not be loaded."
    const val booksNone = "No codebook covers this recording."
    const val offline = "Tagging needs a connection."
    const val tryAgain = "Try again"

    fun range(start: String, end: String): String = "From $start to $end"
}

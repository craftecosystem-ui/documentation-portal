package com.fieldrepository.app.themes.data

import java.util.Locale
import kotlin.math.roundToInt

object ThemesText {
    const val title = "Themes"
    const val blurb = "Codebooks for tagging passages and answers across interviews."
    const val searchCodebooks = "Search codebooks"
    const val showArchived = "Show archived"
    const val newCodebook = "New codebook"
    const val noCodebooks = "No codebooks yet"
    const val noCodebooksHint = "Create one to start tagging."
    const val noMatch = "No codebooks match this search."
    const val archived = "Archived"
    const val loadFailed = "The codebooks could not be loaded."
    const val codebookFailed = "This codebook could not be loaded."
    const val tryAgain = "Try again"
    const val showMore = "Show more"
    const val cancel = "Cancel"
    const val save = "Save"
    const val none = "None"
    const val change = "Change"
    const val wholeRepository = "Whole repository"

    const val fieldTitle = "Title"
    const val fieldDescription = "Description"
    const val fieldCovers = "Covers"
    const val seedFromQuestionnaire = "Seed from questionnaire"
    const val seedHint = "Each section becomes a theme."
    const val createCodebook = "Create codebook"
    const val createFailed = "The codebook could not be created."
    const val searchToChoose = "Type to search"
    const val noOptions = "Nothing matches."

    const val tabThemes = "Themes"
    const val tabReview = "Review"
    const val tabAnswers = "Answers"
    const val suggestTags = "Suggest tags"
    const val matrix = "Matrix"
    const val export = "Export"
    const val edit = "Edit"
    const val exportXlsx = "Excel (.xlsx)"
    const val exportCsv = "CSV (.csv)"
    const val downloaded = "Downloaded"
    fun downloadedCapped(max: Int): String = "Downloaded. Holds the first ${"%,d".format(max)} accepted tags."
    const val exportFailed = "The export could not be saved."

    const val editCodebook = "Edit codebook"
    const val archivedToggle = "Archived"
    const val archivedHint = "Archived codebooks can't be tagged."
    const val saveFailed = "The change could not be saved."

    const val addTheme = "Add theme"
    const val editTheme = "Edit theme"
    const val fieldName = "Name"
    const val fieldColour = "Colour"
    const val subThemeOf = "Sub-theme of"
    const val retiredToggle = "Retired"
    const val retiredHint = "Hidden from tagging and the matrix."
    const val noThemes = "No themes yet"
    const val noThemesHint = "Add a theme to start tagging."

    const val nothingToReview = "Nothing to review"
    const val nothingToReviewHint = "Suggested tags appear here."
    const val accept = "Accept"
    const val reject = "Reject"
    const val transcriptChanged = "Transcript changed since this tag"
    const val suggested = "Suggested"
    const val answerChanged = "Answer changed since this tag"
    const val openRecording = "Open recording"
    const val decideFailed = "The decision could not be saved."

    const val noAnswers = "No answers here yet"
    const val chooseTheme = "Choose a theme"
    const val tag = "Tag"
    const val tagged = "Tagged"
    const val remove = "Remove"
    const val removed = "Removed"
    const val tagFailed = "The answer could not be tagged."
    const val removeFailed = "The tag could not be removed."
    const val reviewFailed = "The suggestions could not be loaded."
    const val answersFailed = "The answers could not be loaded."

    const val suggestBlurb = "Passages are suggested for you to accept or reject."
    const val recordings = "Recordings"
    const val searchRecordings = "Search recordings"
    const val suggestLimit = "Up to 20 transcribed recordings at a time."
    const val noRecordings = "No recordings here yet."
    const val suggestFailed = "Suggestions could not be started."
    const val findingPassages = "Finding passages…"
    const val stillFinding = "Still finding passages. Check back shortly."
    const val review = "Review"

    const val matrixTitle = "Theme matrix"
    const val matrixFailed = "The matrix could not be loaded."
    const val matrixEmpty = "No accepted tags yet"
    const val matrixEmptyHint = "Accept suggestions or tag passages to fill the matrix."
    const val matrixCapped = "Built from the first 5,000 accepted tags. Export holds the same set."
    const val quotesFailed = "The quotes could not be loaded."

    const val maxRecordings = 20
    const val pollMs = 3_000L
    const val pollLimitMs = 300_000L

    fun reviewCount(n: Int): String = if (n > 0) "$tabReview ($n)" else tabReview
    fun themeCounts(accepted: Int, suggested: Int): String = "$accepted tagged · $suggested to review"
    fun themeCount(n: Int): String = if (n == 1) "1 theme" else "$n themes"
    fun capped(n: Int): String = "Showing the $n most recently changed. Search to find the rest."
    fun retiredSection(n: Int): String = "Retired ($n)"
    fun suggestionsToReview(n: Int): String = if (n == 1) "1 suggestion to review" else "$n suggestions to review"
    fun stayedOnServer(n: Int): String = if (n == 1) "1 recording stayed on this server" else "$n recordings stayed on this server"
    fun picked(n: Int): String = "$n of $maxRecordings chosen"
    fun totalTagged(n: Int): String = "$n tagged"
    fun showAll(n: Int): String = "Show all $n"
    fun shownOf(shown: Int, total: Int): String = "$shown of $total interviews"
    fun confidence(value: Double): String {
        val percent = (if (value <= 1.0) value * 100 else value).roundToInt().coerceIn(0, 100)
        return "$percent% confidence"
    }
    fun clock(ms: Long): String {
        val total = (ms / 1000).coerceAtLeast(0)
        val h = total / 3600
        val m = (total % 3600) / 60
        val sec = total % 60
        return if (h > 0) "%d:%02d:%02d".format(Locale.ROOT, h, m, sec) else "%d:%02d".format(Locale.ROOT, m, sec)
    }
    fun openAt(ms: Long): String = "Open at ${clock(ms)}"
    fun retryIn(seconds: Int): String = when {
        seconds < 60 -> "Try again in $seconds s."
        seconds < 3_600 -> "Try again in ${(seconds + 59) / 60} min."
        else -> "Try again in ${(seconds + 3_599) / 3_600} h."
    }
}

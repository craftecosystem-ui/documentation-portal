package com.fieldrepository.app.data

const val FEEDBACK_PAGE_SIZE: Int = 50

data class FeedbackPage(val items: List<FeedbackDto>, val total: Int?)

fun feedbackTotalOf(header: String?): Int? = header?.trim()?.toIntOrNull()?.takeIf { it >= 0 }

fun feedbackHasMore(loaded: Int, lastPageSize: Int, total: Int?): Boolean =
    if (total != null) loaded < total else lastPageSize >= FEEDBACK_PAGE_SIZE

fun mergeFeedbackPage(current: List<FeedbackDto>, next: List<FeedbackDto>): List<FeedbackDto> {
    val seen = current.mapTo(HashSet()) { it.id }
    return current + next.filter { it.id !in seen }
}

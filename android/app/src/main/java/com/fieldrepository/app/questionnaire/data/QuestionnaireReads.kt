package com.fieldrepository.app.questionnaire.data

import com.fieldrepository.app.data.attempt
import retrofit2.HttpException
import retrofit2.Response
import java.io.IOException

internal data class ServerAnswer<T>(val body: T, val stored: Boolean)

internal fun <T : Any> Response<T>.answer(): ServerAnswer<T> {
    if (!isSuccessful) throw HttpException(this)
    val given = body() ?: throw IOException("The answer was empty")
    return ServerAnswer(given, stored = raw().cacheResponse != null && raw().networkResponse == null)
}

internal fun QSessionDetail.broughtUpTo(row: QSession): QSessionDetail = copy(
    version = row.version, title = row.title, note = row.note, legacyTitle = row.legacyTitle,
    questionnaire = row.questionnaire ?: questionnaire, workshop = row.workshop, designWorkshopId = row.designWorkshopId,
    sessionDate = row.sessionDate, startedAt = row.startedAt, closedAt = row.closedAt, state = row.state, purpose = row.purpose,
    participantCount = row.participantCount, place = row.place, location = row.location, crafts = row.crafts,
    craftsByHand = row.craftsByHand, languageCode = row.languageCode, languageOther = row.languageOther,
    joinCode = row.joinCode, joinQr = row.joinQr, participants = row.participants, researchers = row.researchers,
    respondents = row.respondents, status = row.status, submittedAt = row.submittedAt, reviewReasons = row.reviewReasons,
    counts = row.counts, source = row.source, deletedAt = row.deletedAt, recordBy = row.recordBy, progress = row.progress ?: progress
)

class QuestionnaireReads(private val api: QuestionnaireApi, private val rows: OfflineRows) {
    data class Paged<T>(val items: List<T>, val nextCursor: String?, val offline: Boolean, val totals: QSessionTotals? = null)

    suspend fun sessionsPage(filters: QuestionnaireFilters, cursor: String? = null, limit: Int = 30, state: String? = null): Paged<QSession> {
        val wanted = state?.takeIf { it != "all" }
        val before = rows.sessionIds()
        return attempt { api.sessionsFiltered(filters.toParams(), cursor, limit, wanted).answer() }.fold(
            { (page, stored) ->
                if (stored) {
                    Paged(rows.joinSessions(page.items, filters, first = cursor == null), page.nextCursor, true, page.totals.takeIf { page.nextCursor != null })
                } else {
                    val _ = attempt {
                        if (cursor == null && wanted == null && filters.isEmpty) rows.dropGoneSessions(page.items, page.nextCursor == null, before)
                        rows.keepSessions(page.items)
                    }
                    Paged(page.items, page.nextCursor, false, page.totals)
                }
            },
            { if (cursor != null) throw it else Paged(rows.sessions(filters), null, true) }
        )
    }

    suspend fun recordingsPage(filters: QuestionnaireFilters, cursor: String? = null, limit: Int = 30, sort: String? = null): Paged<QRecording> {
        val order = sort ?: RecordingSort.ADDED
        val before = rows.recordingIds()
        return attempt { api.recordings(filters.toParams(), cursor, limit, sort = sort).answer() }.fold(
            { (page, stored) ->
                if (stored) {
                    Paged(rows.joinRecordings(page.items, filters, order, first = cursor == null), page.nextCursor, true)
                } else {
                    val _ = attempt {
                        if (cursor == null && filters.isEmpty) rows.dropGoneRecordings(page.items, order, page.nextCursor == null, before)
                        rows.keepRecordings(page.items)
                    }
                    Paged(page.items, page.nextCursor, false)
                }
            },
            { if (cursor != null) throw it else Paged(rows.recordings(filters, order), null, true) }
        )
    }

    suspend fun session(id: String): QSessionDetail {
        val (detail, stored) = api.sessionPage(id).answer()
        val newer = if (stored) rows.session(id)?.takeIf { it.version > detail.version } else null
        return newer?.let(detail::broughtUpTo) ?: detail
    }

    suspend fun sessionRow(id: String): QSession = attempt { api.sessionSummary(id).answer() }.fold(
        { (row, stored) -> if (stored) rows.session(id)?.takeIf { it.version > row.version } ?: row else row },
        { failure -> if (failure is HttpException && failure.code() < 500) throw failure else rows.session(id) ?: throw failure }
    )

    suspend fun refresh(ids: Collection<String>) {
        for (id in ids) {
            val fresh = attempt { api.sessionSummary(id).answer() }
            val failure = fresh.exceptionOrNull()
            if (failure != null && failure !is HttpException) return
            fresh.getOrNull()?.takeUnless { it.stored }?.let { rows.keepSessions(listOf(it.body)) }
        }
    }
}

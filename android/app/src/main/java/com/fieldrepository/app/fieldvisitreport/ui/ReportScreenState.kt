package com.fieldrepository.app.fieldvisitreport.ui

import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.fieldrepository.app.data.attempt
import com.fieldrepository.app.fieldvisitreport.data.FieldVisitReport
import com.fieldrepository.app.fieldvisitreport.data.ReportLimits
import com.fieldrepository.app.fieldvisitreport.data.ReportRepository
import com.fieldrepository.app.fieldvisitreport.data.reportFailure
import kotlin.time.TimeSource
import kotlinx.coroutines.delay
import retrofit2.HttpException

internal data class LinkedReport(
    val id: String,
    val report: FieldVisitReport? = null,
    val gone: Boolean = false,
    val failure: String? = null,
)

@Stable
internal class ReportScreenState(private val repository: ReportRepository, private val workshopId: String) {
    var items by mutableStateOf<List<FieldVisitReport>?>(null)
        private set
    var nextCursor by mutableStateOf<String?>(null)
        private set
    var canGenerate by mutableStateOf(false)
        private set
    var failure by mutableStateOf<String?>(null)
        private set
    var loadingMore by mutableStateOf(false)
        private set
    var moreFailed by mutableStateOf(false)
        private set
    var gaveUp by mutableStateOf(false)
        private set
    var round by mutableIntStateOf(0)
        private set
    var detail by mutableStateOf<FieldVisitReport?>(null)
        private set
    var detailFailed by mutableStateOf(false)
        private set
    var detailRound by mutableIntStateOf(0)
        private set
    var linkedRound by mutableIntStateOf(0)
        private set
    private var linked by mutableStateOf<LinkedReport?>(null)
    private var pagedOn = false

    fun selected(id: String?): FieldVisitReport? = items?.let { list ->
        if (id == null) list.firstOrNull() else list.firstOrNull { it.id == id } ?: linkedFor(id)?.report
    }

    fun missing(id: String?): Boolean = id != null && items?.none { it.id == id } == true

    fun linkedFor(id: String?): LinkedReport? = linked?.takeIf { id != null && it.id == id }

    fun detailFor(report: FieldVisitReport?): FieldVisitReport? = detail?.takeIf { report != null && it.id == report.id }

    suspend fun poll() {
        val started = TimeSource.Monotonic.markNow()
        gaveUp = false
        if (round > 0) delay(ReportLimits.POLL_EVERY_MS)
        var failures = 0
        while (true) {
            val page = attempt { repository.page(workshopId) }.getOrElse { error ->
                if (items == null) {
                    failure = reportFailure(error, ReportCopy.LIST_FAILED, ReportCopy.LIST_FAILED)
                    return
                }
                null
            }
            if (page == null) {
                if (items.orEmpty().none { it.pending }) return
                failures += 1
                if (failures >= ReportLimits.POLL_FAILURES_MAX ||
                    started.elapsedNow().inWholeMilliseconds >= ReportLimits.POLL_FOR_MS
                ) {
                    gaveUp = true
                    return
                }
                delay(ReportLimits.pollBackoff(failures))
                continue
            }
            failures = 0
            items = merged(page.items, items.orEmpty())
            if (!pagedOn) nextCursor = page.nextCursor
            canGenerate = page.canGenerate
            failure = null
            if (page.items.none { it.pending }) return
            if (started.elapsedNow().inWholeMilliseconds >= ReportLimits.POLL_FOR_MS) {
                gaveUp = true
                return
            }
            delay(ReportLimits.POLL_EVERY_MS)
        }
    }

    suspend fun more() {
        val cursor = nextCursor ?: return
        if (loadingMore) return
        loadingMore = true
        moreFailed = false
        attempt { repository.page(workshopId, cursor) }
            .onSuccess { page ->
                pagedOn = true
                val known = items.orEmpty().map { it.id }.toSet()
                items = items.orEmpty() + page.items.filter { it.id !in known }
                nextCursor = page.nextCursor
            }
            .onFailure { moreFailed = true }
        loadingMore = false
    }

    suspend fun loadLinked(id: String) {
        attempt { repository.report(id) }
            .onSuccess { found ->
                linked = if (found.workshopId == workshopId) LinkedReport(id, report = found) else LinkedReport(id, gone = true)
            }
            .onFailure { error ->
                linked = if (error is HttpException && error.code() in GONE_CODES) {
                    LinkedReport(id, gone = true)
                } else {
                    LinkedReport(id, failure = reportFailure(error, ReportCopy.LIST_FAILED, ReportCopy.LIST_FAILED))
                }
            }
    }

    fun retryLinked() {
        linked = null
        linkedRound += 1
    }

    suspend fun loadDetail(report: FieldVisitReport) {
        detailFailed = false
        attempt { repository.report(report.id) }
            .onSuccess { detail = it }
            .onFailure { detailFailed = true }
    }

    fun added(report: FieldVisitReport) {
        items = merged(listOf(report), items.orEmpty())
        round += 1
    }

    fun recheck() {
        failure = null
        round += 1
    }

    fun retryDetail() {
        detailRound += 1
    }

    private companion object {
        val GONE_CODES = setOf(403, 404)
    }

    private fun merged(fresh: List<FieldVisitReport>, current: List<FieldVisitReport>): List<FieldVisitReport> {
        val seen = fresh.map { it.id }.toSet()
        return fresh + current.filter { it.id !in seen }
    }
}

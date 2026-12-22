package com.fieldrepository.app.fieldvisitreport.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.fieldrepository.app.analytics.ScreenAction
import com.fieldrepository.app.analytics.trackAction
import com.fieldrepository.app.archive.data.ArchiveCitation
import com.fieldrepository.app.archive.ui.ArchiveWaitLine
import com.fieldrepository.app.archive.ui.citationEntry
import com.fieldrepository.app.data.attempt
import com.fieldrepository.app.explorer.ui.ExplorerMediaDialog
import com.fieldrepository.app.fieldvisitreport.data.FieldVisitReport
import com.fieldrepository.app.fieldvisitreport.data.ReportFormat
import com.fieldrepository.app.fieldvisitreport.data.ReportRepository
import com.fieldrepository.app.fieldvisitreport.data.ReportStatus
import com.fieldrepository.app.fieldvisitreport.data.reportFailure
import com.fieldrepository.app.ui.ActionRow
import com.fieldrepository.app.ui.FieldCircularProgressIndicator
import com.fieldrepository.app.ui.FieldLinearProgressIndicator
import com.fieldrepository.app.ui.Text
import com.fieldrepository.app.ui.field
import kotlinx.coroutines.launch

private val TWO_PANES = 840.dp

@Composable
fun WorkshopReportScreen(
    workshopId: String,
    onError: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val repository = remember(context) { ReportRepository.get(context) }
    val state = remember(repository, workshopId) { ReportScreenState(repository, workshopId) }
    var selectedId by rememberSaveable(workshopId) { mutableStateOf<String?>(null) }
    var makeKey by rememberSaveable(workshopId) { mutableStateOf<String?>(null) }
    var making by remember(workshopId) { mutableStateOf(false) }
    var fetching by remember(workshopId) { mutableStateOf(false) }
    var playing by remember(workshopId) { mutableStateOf<ArchiveCitation?>(null) }
    val scope = rememberCoroutineScope()

    LaunchedEffect(state, state.round) { state.poll() }
    val missingId = selectedId?.takeIf { state.missing(it) }
    LaunchedEffect(state, missingId, state.linkedRound) {
        if (missingId != null && state.linkedFor(missingId) == null) state.loadLinked(missingId)
    }
    val selected = state.selected(selectedId)
    val linked = state.linkedFor(missingId)
    LaunchedEffect(state, selected?.id, selected?.done, selected?.finishedAt, state.detailRound) {
        if (selected != null && selected.done) state.loadDetail(selected)
    }

    fun make() {
        scope.launch {
            making = true
            val key = makeKey ?: ReportRepository.clientKey().also { makeKey = it }
            attempt { repository.make(workshopId, key) }
                .onSuccess {
                    makeKey = null
                    selectedId = it.id
                    state.added(it)
                }
                .onFailure { onError(reportFailure(it, ReportCopy.MAKE_FAILED, ReportCopy.OFFLINE)) }
            making = false
        }
    }

    fun fetch(report: FieldVisitReport, format: String, share: Boolean) {
        scope.launch {
            fetching = true
            attempt { repository.file(report, format, reuse = share) }
                .onSuccess { file ->
                    if (share) {
                        if (ReportFiles.share(context, file, format, ReportCopy.TITLE)) trackAction(ScreenAction.SHARE)
                    } else if (!ReportFiles.open(context, file, format)) {
                        onError(ReportCopy.NO_VIEWER)
                    }
                }
                .onFailure { onError(reportFailure(it, ReportCopy.FILE_FAILED, ReportCopy.FILE_OFFLINE)) }
            fetching = false
        }
    }

    Column(
        modifier = modifier.fillMaxWidth().testTag("workshop.report"),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(
                ReportCopy.TITLE,
                display = true,
                style = MaterialTheme.typography.headlineSmall,
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.semantics { heading() },
            )
            selected?.coverage?.workshop?.title?.takeIf { it.isNotBlank() }?.let {
                Text(it, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.field.body)
            }
            ReportCopy.workshopLine(selected?.coverage?.workshop).takeIf { it.isNotEmpty() }?.let {
                Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.field.muted)
            }
        }
        val items = state.items
        val failure = state.failure
        when {
            items == null && failure != null -> {
                Text(failure, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error)
                ActionRow {
                    OutlinedButton(onClick = state::recheck, modifier = Modifier.heightIn(min = 48.dp)) { Text(ReportCopy.TRY_AGAIN) }
                }
            }
            items == null -> ArchiveWaitLine(ReportCopy.LOADING)
            selected == null && missingId != null && linked?.failure != null -> {
                Text(linked.failure, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error)
                ActionRow {
                    OutlinedButton(onClick = state::retryLinked, modifier = Modifier.heightIn(min = 48.dp)) { Text(ReportCopy.TRY_AGAIN) }
                }
            }
            selected == null && missingId != null && linked?.gone == true -> {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(MaterialTheme.field.surface100, RoundedCornerShape(16.dp))
                        .padding(20.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Text(ReportCopy.GONE, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurface)
                    Text(ReportCopy.GONE_BODY, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.field.muted)
                }
                ActionRow {
                    OutlinedButton(onClick = { selectedId = null }, modifier = Modifier.heightIn(min = 48.dp)) { Text(ReportCopy.ALL_REPORTS) }
                }
            }
            selected == null && missingId != null -> ArchiveWaitLine(ReportCopy.LOADING)
            selected == null -> {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(MaterialTheme.field.surface100, RoundedCornerShape(16.dp))
                        .padding(20.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Text(ReportCopy.EMPTY, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurface)
                    Text(ReportCopy.DESCRIPTION, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.field.muted)
                }
                if (state.canGenerate) MakeButton(again = false, making = making, onMake = ::make)
            }
            else -> {
                if (state.canGenerate) MakeButton(again = true, making = making, onMake = ::make)
                val body: @Composable (Modifier) -> Unit = { bodyModifier ->
                    ReportBody(
                        report = selected,
                        detail = state.detailFor(selected),
                        detailFailed = state.detailFailed,
                        gaveUp = state.gaveUp,
                        fetching = fetching,
                        onCheckAgain = state::recheck,
                        onRetryDetail = state::retryDetail,
                        onDownload = { format -> fetch(selected, format, share = false) },
                        onShare = { fetch(selected, ReportFormat.PDF, share = true) },
                        onPlay = { playing = it },
                        modifier = bodyModifier,
                    )
                }
                val attempts: @Composable (Modifier) -> Unit = { listModifier ->
                    ReportAttempts(
                        items = items,
                        selectedId = selected.id,
                        onSelect = { selectedId = it },
                        hasMore = state.nextCursor != null,
                        loadingMore = state.loadingMore,
                        moreFailed = state.moreFailed,
                        onMore = { scope.launch { state.more() } },
                        modifier = listModifier,
                    )
                }
                BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
                    if (maxWidth >= TWO_PANES) {
                        Row(horizontalArrangement = Arrangement.spacedBy(24.dp), verticalAlignment = Alignment.Top) {
                            body(Modifier.weight(1f))
                            attempts(Modifier.width(300.dp))
                        }
                    } else {
                        Column(verticalArrangement = Arrangement.spacedBy(24.dp)) {
                            body(Modifier)
                            attempts(Modifier)
                        }
                    }
                }
            }
        }
    }

    playing?.let { citation ->
        val entry = remember(citation) { citationEntry(citation) }
        ExplorerMediaDialog(
            entries = listOf(entry),
            start = 0,
            startSeconds = citation.startMs.coerceAtLeast(0L) / 1000.0,
            onSave = null,
            onDismiss = { playing = null },
            positioned = false,
        )
    }
}

@Composable
private fun MakeButton(again: Boolean, making: Boolean, onMake: () -> Unit) {
    ActionRow {
        Button(onClick = onMake, enabled = !making, modifier = Modifier.heightIn(min = 48.dp).testTag("report.make")) {
            if (making) {
                FieldCircularProgressIndicator(modifier = Modifier.size(16.dp))
            } else {
                Icon(Icons.Filled.Description, contentDescription = null, modifier = Modifier.size(18.dp))
            }
            Spacer(Modifier.width(8.dp))
            Text(
                when {
                    making -> ReportCopy.MAKING
                    again -> ReportCopy.MAKE_AGAIN
                    else -> ReportCopy.MAKE
                }
            )
        }
    }
}

@Composable
private fun ReportBody(
    report: FieldVisitReport,
    detail: FieldVisitReport?,
    detailFailed: Boolean,
    gaveUp: Boolean,
    fetching: Boolean,
    onCheckAgain: () -> Unit,
    onRetryDetail: () -> Unit,
    onDownload: (String) -> Unit,
    onShare: () -> Unit,
    onPlay: (ArchiveCitation) -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(modifier = modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(16.dp)) {
        val meta = listOf(
            ReportCopy.madeAt(report),
            report.requestedBy?.name?.takeIf { it.isNotBlank() }?.let(ReportCopy::by).orEmpty(),
            if (report.done) ReportCopy.sizeLine(report) else "",
        ).filter { it.isNotBlank() }.joinToString(" · ")
        if (meta.isNotEmpty()) Text(meta, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.field.muted)

        if (report.done && report.formats.isNotEmpty()) {
            ActionRow {
                report.formats.forEach { format ->
                    if (format == ReportFormat.PDF) {
                        Button(onClick = { onDownload(format) }, enabled = !fetching, modifier = Modifier.heightIn(min = 48.dp).testTag("report.download.$format")) {
                            Icon(Icons.Filled.Download, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(8.dp))
                            Text(ReportCopy.download(format))
                        }
                    } else {
                        OutlinedButton(onClick = { onDownload(format) }, enabled = !fetching, modifier = Modifier.heightIn(min = 48.dp).testTag("report.download.$format")) {
                            Icon(Icons.Filled.Download, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(8.dp))
                            Text(ReportCopy.download(format))
                        }
                    }
                }
                OutlinedButton(onClick = onShare, enabled = !fetching, modifier = Modifier.heightIn(min = 48.dp).testTag("report.share")) {
                    Icon(Icons.Filled.Share, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text(ReportCopy.SHARE)
                }
            }
        }

        if (report.pending) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(MaterialTheme.field.surface100, RoundedCornerShape(12.dp))
                    .padding(12.dp)
                    .semantics { liveRegion = LiveRegionMode.Polite },
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        if (gaveUp) ReportCopy.STILL_WORKING else ReportCopy.progressLine(report),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.field.body,
                        modifier = Modifier.weight(1f),
                    )
                    if (gaveUp) {
                        TextButton(onClick = onCheckAgain, modifier = Modifier.heightIn(min = 48.dp)) { Text(ReportCopy.CHECK_AGAIN) }
                    }
                }
                val progress = report.progress
                if (progress != null && progress.total > 0 && report.status != ReportStatus.QUEUED) {
                    val fraction = (progress.done.toFloat() / progress.total).coerceIn(0.04f, 0.9f)
                    FieldLinearProgressIndicator(progress = { fraction }, modifier = Modifier.fillMaxWidth())
                } else {
                    FieldLinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                }
            }
        }

        if (report.failed) {
            Text(
                report.error?.takeIf { it.isNotBlank() } ?: ReportCopy.FAILED,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.error,
            )
        }

        if (report.warnings.isNotEmpty()) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(MaterialTheme.field.warningContainer, RoundedCornerShape(12.dp))
                    .padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                report.warnings.forEach { warning ->
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Icon(Icons.Filled.Warning, contentDescription = null, tint = MaterialTheme.field.onWarningContainer, modifier = Modifier.size(18.dp))
                        Text(warning, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.field.onWarningContainer)
                    }
                }
            }
        }

        val coverage = (detail ?: report).coverage
        if (report.done && coverage != null) {
            Glance(coverage)
            People(coverage)
            Coverage(coverage)
            when {
                detail != null -> Findings(coverage, detail.sections, onPlay)
                detailFailed -> Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(ReportCopy.DETAIL_FAILED, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error, modifier = Modifier.weight(1f))
                    TextButton(onClick = onRetryDetail, modifier = Modifier.heightIn(min = 48.dp)) { Text(ReportCopy.TRY_AGAIN) }
                }
                else -> ArchiveWaitLine(ReportCopy.LOADING)
            }
            FollowUps(coverage)
            Consent(coverage)
        }
    }
}

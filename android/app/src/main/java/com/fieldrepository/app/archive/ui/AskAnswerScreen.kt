package com.fieldrepository.app.archive.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.fieldrepository.app.analytics.ScreenAction
import com.fieldrepository.app.analytics.trackAction
import com.fieldrepository.app.archive.data.ArchiveAnswer
import com.fieldrepository.app.archive.data.ArchiveCitation
import com.fieldrepository.app.archive.data.ArchiveLimits
import com.fieldrepository.app.archive.data.ArchiveRepository
import com.fieldrepository.app.archive.data.ArchiveText
import com.fieldrepository.app.archive.data.archiveFailure
import com.fieldrepository.app.data.attempt
import com.fieldrepository.app.explorer.data.ExplorerEntry
import com.fieldrepository.app.explorer.ui.ExplorerMediaDialog
import com.fieldrepository.app.ui.ActionRow
import com.fieldrepository.app.ui.AppToggle
import com.fieldrepository.app.ui.Text
import com.fieldrepository.app.ui.field
import kotlin.time.TimeSource
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

@Composable
fun AskAnswerScreen(
    answerId: String,
    onDeleted: () -> Unit,
    onError: (String) -> Unit,
    onUnavailable: () -> Unit,
    modifier: Modifier = Modifier,
) {
    ArchiveGate(onUnavailable = onUnavailable, modifier = modifier) {
        AnswerPage(answerId = answerId, onDeleted = onDeleted, onError = onError, modifier = modifier)
    }
}

@Composable
private fun AnswerPage(
    answerId: String,
    onDeleted: () -> Unit,
    onError: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val repository = remember(context) { ArchiveRepository.get(context) }
    var answer by remember(answerId) { mutableStateOf<ArchiveAnswer?>(null) }
    var cached by remember(answerId) { mutableStateOf(false) }
    var failure by remember(answerId) { mutableStateOf<String?>(null) }
    var sharing by remember(answerId) { mutableStateOf(false) }
    var deleting by remember(answerId) { mutableStateOf(false) }
    var confirmDelete by rememberSaveable(answerId) { mutableStateOf(false) }
    var playing by remember(answerId) { mutableStateOf<ArchiveCitation?>(null) }
    var polling by remember(answerId) { mutableStateOf(true) }
    var round by remember(answerId) { mutableIntStateOf(0) }
    val coroutines = rememberCoroutineScope()

    LaunchedEffect(answerId, round) {
        polling = true
        failure = null
        val started = TimeSource.Monotonic.markNow()
        var misses = 0
        while (true) {
            val read = attempt { repository.answer(answerId) }
                .onSuccess { fresh ->
                    answer = fresh.value
                    cached = fresh.cached
                    failure = null
                }
                .onFailure { if (answer == null) failure = archiveFailure(it, ArchiveCopy.ANSWER_FAILED, ArchiveCopy.OFFLINE) }
            val current = answer ?: break
            if (!current.pending) break
            if (started.elapsedNow().inWholeMilliseconds >= ArchiveLimits.POLL_FOR_MS) break
            misses = if (read.isSuccess && !cached) 0 else misses + 1
            delay(ArchiveLimits.pollDelay(misses))
        }
        polling = false
    }

    Column(
        modifier = modifier.fillMaxWidth().testTag("ask.answer"),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        val shown = answer
        when {
            shown != null -> AnswerBody(
                answer = shown,
                cached = cached,
                polling = polling,
                sharing = sharing,
                deleting = deleting,
                onShare = { next ->
                    coroutines.launch {
                        sharing = true
                        attempt { repository.share(answerId, next) }
                            .onSuccess {
                                answer = it
                                if (next) trackAction(ScreenAction.SHARE)
                            }
                            .onFailure { onError(archiveFailure(it, ArchiveCopy.SHARE_FAILED, ArchiveCopy.OFFLINE)) }
                        sharing = false
                    }
                },
                onDelete = { confirmDelete = true },
                onPlay = { playing = it },
                onCheckAgain = { round++ },
            )
            failure != null -> {
                Text(
                    failure.orEmpty(),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.error,
                )
                CheckAgain(onClick = { round++ })
            }
            else -> ArchiveWaitLine(null)
        }
    }

    if (confirmDelete) {
        AlertDialog(
            onDismissRequest = { if (!deleting) confirmDelete = false },
            title = { Text(ArchiveCopy.CONFIRM_DELETE) },
            confirmButton = {
                TextButton(
                    onClick = {
                        coroutines.launch {
                            deleting = true
                            attempt { repository.delete(answerId) }
                                .onSuccess {
                                    trackAction(ScreenAction.DELETE)
                                    confirmDelete = false
                                    onDeleted()
                                }
                                .onFailure {
                                    confirmDelete = false
                                    onError(archiveFailure(it, ArchiveCopy.DELETE_FAILED, ArchiveCopy.OFFLINE))
                                }
                            deleting = false
                        }
                    },
                    enabled = !deleting,
                    colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error),
                    modifier = Modifier.heightIn(min = 48.dp).testTag("ask.delete.confirm"),
                ) { Text(ArchiveCopy.DELETE) }
            },
            dismissButton = {
                TextButton(
                    onClick = { confirmDelete = false },
                    enabled = !deleting,
                    modifier = Modifier.heightIn(min = 48.dp),
                ) { Text(ArchiveCopy.CANCEL) }
            },
        )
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
private fun AnswerBody(
    answer: ArchiveAnswer,
    cached: Boolean,
    polling: Boolean,
    sharing: Boolean,
    deleting: Boolean,
    onShare: (Boolean) -> Unit,
    onDelete: () -> Unit,
    onPlay: (ArchiveCitation) -> Unit,
    onCheckAgain: () -> Unit,
) {
    Column(modifier = Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(
            answer.question,
            display = true,
            style = MaterialTheme.typography.headlineSmall,
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.semantics { heading() },
        )
        val meta = ArchiveText.meta(answer)
        if (meta.isNotEmpty()) {
            Text(meta, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.field.muted)
        }
        if (cached) {
            Text(ArchiveCopy.SAVED_COPY, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.field.muted)
        }
        when {
            answer.pending && polling -> ArchiveWaitLine(ArchiveCopy.QUEUED)
            answer.pending -> {
                Text(
                    ArchiveCopy.STILL_WORKING,
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.field.muted,
                )
                CheckAgain(onClick = onCheckAgain)
            }
            answer.failed -> Text(
                ArchiveCopy.FAILED,
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.error,
            )
            answer.notCovered -> Text(
                ArchiveCopy.NOT_COVERED,
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurface,
            )
            else -> Text(
                answer.answer.orEmpty(),
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurface,
            )
        }
        val notes = listOfNotNull(
            answer.recordings.takeIf { answer.done && it > 0 }?.let { ArchiveCopy.fromRecordings(it) },
            answer.withheld.takeIf { it > 0 }?.let { ArchiveCopy.withheld(it) },
            ArchiveCopy.TRUNCATED.takeIf { answer.truncated },
        )
        notes.forEach { line ->
            Text(line, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.field.muted)
        }
        answer.citations.forEachIndexed { index, citation ->
            key(citation.turnId ?: "${citation.mediaId}:$index") {
                CitationRow(citation = citation, onPlay = { onPlay(citation) })
            }
        }
        if (answer.canShare) {
            AppToggle(
                label = ArchiveCopy.SHARE,
                checked = answer.shared,
                onCheckedChange = onShare,
                enabled = answer.done && !cached,
                busy = sharing,
                modifier = Modifier.testTag("ask.share"),
            )
        }
        if (answer.canDelete) {
            ActionRow {
                OutlinedButton(
                    onClick = onDelete,
                    enabled = !deleting && !cached,
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.error),
                    modifier = Modifier.heightIn(min = 48.dp).testTag("ask.delete"),
                ) { Text(ArchiveCopy.DELETE) }
            }
        }
    }
}

@Composable
private fun CheckAgain(onClick: () -> Unit) {
    ActionRow {
        OutlinedButton(
            onClick = onClick,
            modifier = Modifier.heightIn(min = 48.dp).testTag("ask.checkAgain"),
        ) { Text(ArchiveCopy.CHECK_AGAIN) }
    }
}

@Composable
internal fun CitationRow(citation: ArchiveCitation, onPlay: () -> Unit) {
    val source = listOfNotNull(
        citation.recording.title?.takeIf { it.isNotBlank() },
        citation.recording.recorded?.takeIf { it.isNotBlank() },
        ArchiveText.clock(citation.startMs),
    ).joinToString(" · ")
    Surface(
        onClick = onPlay,
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("ask.citation"),
    ) {
        Row(
            modifier = Modifier.padding(12.dp),
            verticalAlignment = Alignment.Top,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Icon(
                Icons.Filled.PlayArrow,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(20.dp),
            )
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    "“${citation.quote}”",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Text(source, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.field.muted)
            }
        }
    }
}

internal fun citationEntry(citation: ArchiveCitation): ExplorerEntry = ExplorerEntry(
    name = citation.recording.title?.takeIf { it.isNotBlank() } ?: citation.mediaId,
    path = citation.mediaId,
    mediaId = citation.mediaId,
    mediaType = citation.recording.mediaType?.takeIf { it.isNotBlank() } ?: "AUDIO",
    transcriptAvailable = true,
)

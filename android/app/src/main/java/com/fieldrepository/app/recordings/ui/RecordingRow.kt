package com.fieldrepository.app.recordings.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.fieldrepository.app.recordings.data.Recording
import com.fieldrepository.app.recordings.data.RecordingsShown
import com.fieldrepository.app.recordings.data.RecordingsText
import com.fieldrepository.app.transcript.data.PipelineStatus
import com.fieldrepository.app.transcript.data.TranscriptFormat
import com.fieldrepository.app.transcript.ui.Pill
import com.fieldrepository.app.transcript.ui.PillTone
import com.fieldrepository.app.ui.FieldCheckbox
import com.fieldrepository.app.ui.Text
import com.fieldrepository.app.ui.field

internal fun waitsForTranscript(recording: Recording): Boolean =
    recording.transcript?.status?.let { PipelineStatus.working(it) || it == PipelineStatus.WAITING_FOR_CONSENT } == true

internal fun failed(recording: Recording): Boolean = recording.transcript?.status == PipelineStatus.NEEDS_ATTENTION

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun RecordingPills(recording: Recording, links: RecordingLinks?, inBin: Boolean = false) {
    val reason = if (inBin) null else RecordingsText.waitingReason(recording)
    reason?.let { Text(it, color = MaterialTheme.field.body, style = MaterialTheme.typography.bodySmall, modifier = Modifier.testTag("recordings.reason")) }
    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        recording.transcript?.takeIf { !inBin && (reason == null || failed(recording)) }?.let { Pill(RecordingsText.state(it.status), if (it.status == PipelineStatus.READY) PillTone.MODEL else PillTone.PLAIN) }
        recording.language?.let { Pill(it.shown) }
        recording.transcript?.durationMs?.let { Pill(TranscriptFormat.length(it)) }
        if (recording.isPrivate) Pill("Private", PillTone.QUIET)
        recording.link?.let { Pill("${links?.label(it.type) ?: "Record"}: ${it.name}") }
        recording.daysLeft?.let { Pill(RecordingsText.daysLeft(it), PillTone.QUIET) }
    }
}

@Composable
internal fun RecordingRow(
    recording: Recording,
    shown: RecordingsShown,
    links: RecordingLinks?,
    onOpen: () -> Unit,
    ticked: Boolean = false,
    onTick: ((Boolean) -> Unit)? = null,
    onRestore: () -> Unit = {},
    onDeleteForGood: () -> Unit = {},
    onRetry: () -> Unit = {},
) {
    Column(Modifier.fillMaxWidth().testTag("recordings.row")) {
        Row(verticalAlignment = Alignment.Top) {
            if (onTick != null && shown != RecordingsShown.BIN) {
                FieldCheckbox(ticked, onTick, Modifier.semantics { contentDescription = "Select ${recording.title}" })
            }
            Column(Modifier.weight(1f).padding(vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(recording.title, color = MaterialTheme.colorScheme.onSurface, fontWeight = FontWeight.SemiBold)
                recording.foundIn?.let { found ->
                    Text(found.text, color = MaterialTheme.field.body, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.testTag("recordings.found"))
                    found.english?.let { Text(it, color = MaterialTheme.field.muted, style = MaterialTheme.typography.bodySmall) }
                }
                if (recording.named) {
                    Text(
                        recording.originalFilename,
                        color = MaterialTheme.field.muted,
                        style = MaterialTheme.typography.bodySmall,
                        maxLines = 1,
                        overflow = TextOverflow.MiddleEllipsis,
                    )
                }
                Text(
                    listOfNotNull(
                        recording.uploader?.shown.takeIf { shown != RecordingsShown.MINE },
                        RecordingsText.at(recording.removedAt ?: recording.createdAt),
                    ).joinToString(" · "),
                    color = MaterialTheme.field.muted,
                    style = MaterialTheme.typography.bodySmall,
                )
                RecordingPills(recording, links, inBin = shown == RecordingsShown.BIN)
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                    if (shown == RecordingsShown.BIN) {
                        if (recording.mayChange) {
                            TextButton(onClick = onDeleteForGood, modifier = Modifier.testTag("recordings.delete.for.good")) {
                                Text("Delete for good", color = MaterialTheme.colorScheme.error)
                            }
                            TextButton(onClick = onRestore) { Text("Put back") }
                        }
                    } else {
                        if (failed(recording) && recording.mayChange) TextButton(onClick = onRetry) { Text("Try again") }
                        TextButton(onClick = onOpen, modifier = Modifier.testTag("recordings.open")) { Text("Open") }
                    }
                }
            }
        }
        HorizontalDivider(color = MaterialTheme.field.hairline)
    }
}

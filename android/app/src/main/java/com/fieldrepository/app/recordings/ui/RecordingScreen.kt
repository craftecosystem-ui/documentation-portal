package com.fieldrepository.app.recordings.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.InputChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.fieldrepository.app.data.UserDto
import com.fieldrepository.app.data.attempt
import com.fieldrepository.app.data.userMessage
import com.fieldrepository.app.explorer.data.ExplorerBytes
import com.fieldrepository.app.explorer.data.ExplorerDownloads
import com.fieldrepository.app.recordings.data.DownloadNote
import com.fieldrepository.app.recordings.data.Recording
import com.fieldrepository.app.recordings.data.RecordingChange
import com.fieldrepository.app.recordings.data.RecordingsText
import com.fieldrepository.app.recordings.data.remove
import com.fieldrepository.app.recordings.portal.RecordingsPortal
import com.fieldrepository.app.transcript.ui.TranscriptEntry
import com.fieldrepository.app.ui.AppToggle
import com.fieldrepository.app.ui.FieldCircularProgressIndicator
import com.fieldrepository.app.ui.LoadFailedCard
import com.fieldrepository.app.ui.Text
import com.fieldrepository.app.ui.field
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

private enum class RecordingAsk { DOWNLOAD, SHARE, LINK, RENAME, PRIVATE, DELETE }

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun RecordingScreen(
    id: String,
    user: UserDto,
    admin: Boolean,
    links: RecordingLinks,
    onGone: () -> Unit,
    onMessage: (String) -> Unit,
) {
    val context = LocalContext.current
    val api = remember { RecordingsPortal.api(context) }
    val scope = rememberCoroutineScope()
    var recording by remember(id) { mutableStateOf<Recording?>(null) }
    var notes by remember(id) { mutableStateOf<List<DownloadNote>?>(null) }
    var problem by remember(id) { mutableStateOf<String?>(null) }
    var ask by remember { mutableStateOf<RecordingAsk?>(null) }
    var busy by remember { mutableStateOf(false) }
    var loads by remember { mutableIntStateOf(0) }
    val waits = recording?.let(::waitsForTranscript) == true
    LaunchedEffect(id) {
        ExplorerDownloads.store(context).jobs.map { jobs -> jobs.count { it.active } }.distinctUntilChanged().drop(1).collect { loads++ }
    }
    LaunchedEffect(id, loads) {
        attempt { api.one(id) }
            .onSuccess {
                recording = it
                problem = null
            }
            .onFailure { problem = it.userMessage("This recording didn't load.") }
        if (admin) attempt { api.downloads(id).items }.onSuccess { notes = it }
    }
    LaunchedEffect(waits, loads) {
        if (waits) {
            delay(15_000)
            loads++
        }
    }
    val shown = recording
    if (shown == null) {
        val reason = problem
        if (reason == null) FieldCircularProgressIndicator() else LoadFailedCard(reason, onRetry = { problem = null; loads++ })
        return
    }

    fun act(work: suspend () -> Recording) {
        scope.launch {
            busy = true
            problem = null
            attempt { work() }.onSuccess { recording = it }.onFailure { problem = it.userMessage(DID_NOT_WORK) }
            busy = false
        }
    }

    Column(Modifier.fillMaxWidth().testTag("recording.page"), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(shown.title, display = true, style = MaterialTheme.typography.titleLarge, color = MaterialTheme.colorScheme.onBackground)
            if (shown.named) Text(shown.originalFilename, color = MaterialTheme.field.muted, style = MaterialTheme.typography.bodySmall)
            Text(
                listOfNotNull(shown.uploader?.shown, RecordingsText.at(shown.createdAt), ExplorerBytes.format(shown.sizeBytes)).joinToString(" · "),
                color = MaterialTheme.field.muted,
                style = MaterialTheme.typography.bodySmall,
            )
            RecordingPills(shown, links)
        }
        problem?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = { ask = RecordingAsk.DOWNLOAD }, modifier = Modifier.weight(1f).heightIn(min = 48.dp).testTag("recording.download")) {
                Icon(Icons.Filled.Download, contentDescription = null, modifier = Modifier.size(18.dp))
                Text("Download", modifier = Modifier.padding(start = 8.dp))
            }
            if (user.mayTranscribeRecordings) {
                OutlinedButton(
                    onClick = { ask = RecordingAsk.SHARE },
                    enabled = !shown.isPrivate || shown.mayChange,
                    modifier = Modifier.weight(1f).heightIn(min = 48.dp).testTag("recording.share"),
                ) {
                    Icon(Icons.Filled.Share, contentDescription = null, modifier = Modifier.size(18.dp))
                    Text("Share", modifier = Modifier.padding(start = 8.dp))
                }
            }
        }
        key(shown.transcript?.status) { TranscriptEntry(mediaId = shown.id, audio = null, onDownload = { ask = RecordingAsk.DOWNLOAD }) }
        if (shown.mayChange) {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(enabled = !busy, onClick = { ask = RecordingAsk.RENAME }) { Text("Rename") }
                if (shown.named) {
                    OutlinedButton(enabled = !busy, onClick = { act { api.change(id, RecordingChange.title(null)) } }) { Text("Use the original name") }
                }
                if (shown.link == null) {
                    OutlinedButton(enabled = !busy, onClick = { ask = RecordingAsk.LINK }) { Text("Link to a record") }
                } else {
                    OutlinedButton(enabled = !busy, onClick = { act { api.unlink(id) } }) { Text("Unlink") }
                }
            }
            AppToggle(
                label = "Private",
                checked = shown.isPrivate,
                enabled = shown.link == null,
                busy = busy,
                description = if (shown.link != null) "Unlink it first. A linked recording can't be private." else RecordingsText.whoSeesPrivate(shown, user.id),
                onCheckedChange = { on -> if (on) ask = RecordingAsk.PRIVATE else act { api.change(id, RecordingChange.isPrivate(false)) } },
            )
        }
        if (shown.shares.isNotEmpty()) {
            Heading("Shared with")
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                shown.shares.forEach { share ->
                    val name = share.name ?: "Someone"
                    InputChip(
                        selected = false,
                        enabled = !busy,
                        onClick = { act { api.unshare(id, share.id) } },
                        label = { Text(name) },
                        trailingIcon = { Icon(Icons.Filled.Close, contentDescription = "Stop sharing with $name", modifier = Modifier.size(18.dp)) },
                    )
                }
            }
        }
        notes?.let { taken ->
            Heading("Downloads")
            if (taken.isEmpty()) Text("Nobody has downloaded it yet.", color = MaterialTheme.field.muted)
            taken.forEach { note ->
                Text(
                    "${note.who?.shown ?: "Someone"} · ${RecordingsText.downloaded(note.what)} · ${RecordingsText.at(note.at)}",
                    color = MaterialTheme.field.body,
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
        }
        if (shown.mayChange) {
            HorizontalDivider(color = MaterialTheme.field.hairline)
            OutlinedButton(
                enabled = !busy,
                onClick = { ask = RecordingAsk.DELETE },
                colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.error),
                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("recording.delete"),
            ) { Text("Delete") }
        }
    }

    val close = { ask = null }
    when (ask) {
        RecordingAsk.DOWNLOAD -> DownloadRecordingsDialog(listOf(shown), onMessage, close)
        RecordingAsk.SHARE -> ShareRecordingsDialog(listOf(shown), { recording = it.single(); close() }, close)
        RecordingAsk.LINK -> LinkRecordingsDialog(listOf(shown), links, { recording = it.single(); close() }, close)
        RecordingAsk.RENAME -> RenameRecordingDialog(shown, { recording = api.change(id, RecordingChange.title(it)); close() }, close)
        RecordingAsk.PRIVATE -> RecordingDialog(
            title = "Make this recording private?",
            confirm = "Make private",
            onDismiss = close,
            onConfirm = { recording = api.change(id, RecordingChange.isPrivate(true)); close() },
        ) { Text(RecordingsText.privateQuestion(shown)) }
        RecordingAsk.DELETE -> RecordingDialog(
            title = "Delete this recording?",
            confirm = "Delete",
            destructive = true,
            onDismiss = close,
            onConfirm = {
                api.remove(id)
                close()
                onGone()
            },
        ) { Text(RecordingsText.deleteQuestion(shown, shown.link?.let { links.label(it.type) })) }
        null -> Unit
    }
}

@Composable
private fun Heading(text: String) {
    Text(text, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onBackground)
}

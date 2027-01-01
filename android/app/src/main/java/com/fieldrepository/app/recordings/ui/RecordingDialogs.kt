package com.fieldrepository.app.recordings.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Download
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp
import com.fieldrepository.app.data.attempt
import com.fieldrepository.app.data.userMessage
import com.fieldrepository.app.explorer.data.ExplorerDownloads
import com.fieldrepository.app.explorer.data.ExplorerText
import com.fieldrepository.app.recordings.data.LinkBody
import com.fieldrepository.app.recordings.data.Recording
import com.fieldrepository.app.recordings.data.RecordingDownloads
import com.fieldrepository.app.recordings.data.RecordingFile
import com.fieldrepository.app.recordings.data.RecordingsText
import com.fieldrepository.app.recordings.data.ShareBody
import com.fieldrepository.app.recordings.portal.RecordingsPortal
import com.fieldrepository.app.ui.FieldCheckbox
import com.fieldrepository.app.ui.SearchableMultiSelectField
import com.fieldrepository.app.ui.SearchableSelectField
import com.fieldrepository.app.ui.SelectOption
import com.fieldrepository.app.ui.Text
import com.fieldrepository.app.ui.field
import kotlinx.coroutines.launch

internal const val DID_NOT_WORK = "That didn't work. Try again."

class RecordingLinks(
    val kinds: List<SelectOption>,
    val record: @Composable (kind: String, value: String, onPick: (String) -> Unit) -> Unit,
) {
    fun label(kind: String): String? = kinds.firstOrNull { it.value == kind }?.label
}

@Composable
internal fun RecordingDialog(
    title: String,
    confirm: String,
    onDismiss: () -> Unit,
    onConfirm: suspend () -> Unit,
    enabled: Boolean = true,
    destructive: Boolean = false,
    content: @Composable () -> Unit,
) {
    val scope = rememberCoroutineScope()
    var busy by remember { mutableStateOf(false) }
    var problem by remember { mutableStateOf<String?>(null) }
    AlertDialog(
        onDismissRequest = { if (!busy) onDismiss() },
        title = { Text(title) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                content()
                problem?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
            }
        },
        confirmButton = {
            TextButton(
                enabled = enabled && !busy,
                modifier = Modifier.testTag("recordings.confirm"),
                onClick = {
                    scope.launch {
                        busy = true
                        problem = null
                        attempt { onConfirm() }.onFailure { problem = it.userMessage(DID_NOT_WORK) }
                        busy = false
                    }
                },
            ) { Text(confirm, color = if (destructive) MaterialTheme.colorScheme.error else Color.Unspecified) }
        },
        dismissButton = { TextButton(enabled = !busy, onClick = onDismiss) { Text("Cancel") } },
    )
}

@Composable
internal fun DownloadRecordingsDialog(recordings: List<Recording>, onMessage: (String) -> Unit, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val offered = RecordingsText.filesFor(recordings)
    var ticked by rememberSaveable { mutableStateOf(listOf(if (RecordingFile.DOCX in offered) RecordingFile.DOCX else RecordingFile.AUDIO)) }
    val files = ticked.filter { it in offered }

    fun download(chosen: List<RecordingFile>) {
        ExplorerDownloads.start(context, RecordingDownloads.of(recordings, chosen))
        onMessage(ExplorerText.keepsGoing)
        onDismiss()
    }
    RecordingDialog(
        title = "Download ${RecordingsText.whatFor(recordings.size)}",
        confirm = "Download",
        enabled = files.isNotEmpty(),
        onDismiss = onDismiss,
        onConfirm = { download(files) },
    ) {
        if (recordings.size > 1 || files.size > 1) {
            Text(
                "Everything ticked comes as one ZIP. A recording without a transcript comes without one.",
                color = MaterialTheme.field.muted,
                style = MaterialTheme.typography.bodySmall,
            )
        }
        Column {
            offered.forEach { file ->
                val on = file in files
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                    Row(
                        Modifier.weight(1f).heightIn(min = 48.dp)
                            .toggleable(value = on, role = Role.Checkbox) { ticked = if (it) files + file else files - file }
                            .testTag("recordings.file.${file.wire}"),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        FieldCheckbox(checked = on, onCheckedChange = null)
                        Text(file.label, color = MaterialTheme.colorScheme.onSurface, style = MaterialTheme.typography.bodyMedium)
                    }
                    IconButton(onClick = { download(listOf(file)) }, modifier = Modifier.testTag("recordings.only.${file.wire}")) {
                        Icon(Icons.Filled.Download, contentDescription = "Download only this: ${file.label}", tint = MaterialTheme.colorScheme.primary)
                    }
                }
            }
        }
    }
}

@Composable
internal fun LinkRecordingsDialog(recordings: List<Recording>, links: RecordingLinks, onDone: (List<Recording>) -> Unit, onDismiss: () -> Unit) {
    val context = LocalContext.current
    var kind by rememberSaveable { mutableStateOf("") }
    var record by rememberSaveable { mutableStateOf("") }
    val hidden = recordings.any { it.isPrivate }
    RecordingDialog(
        title = "Link ${RecordingsText.whatFor(recordings.size)} to a record",
        confirm = "Link",
        enabled = !hidden && kind.isNotEmpty() && record.isNotEmpty(),
        onDismiss = onDismiss,
        onConfirm = { onDone(RecordingsPortal.api(context).link(LinkBody(recordings.map { it.id }, kind, record)).items) },
    ) {
        Text(RecordingsText.linkNote(recordings), color = MaterialTheme.field.muted, style = MaterialTheme.typography.bodyMedium)
        if (!hidden) {
            SearchableSelectField(
                label = "Kind of record",
                options = links.kinds,
                selectedValue = kind,
                placeholder = "Choose the kind of record",
                includeNone = false,
                onSelect = {
                    kind = it
                    record = ""
                },
            )
            if (kind.isNotEmpty()) links.record(kind, record) { record = it }
        }
    }
}

@Composable
internal fun ShareRecordingsDialog(recordings: List<Recording>, onDone: (List<Recording>) -> Unit, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val api = remember { RecordingsPortal.api(context) }
    var people by remember { mutableStateOf<List<SelectOption>?>(null) }
    var problem by remember { mutableStateOf<String?>(null) }
    var chosen by remember { mutableStateOf(emptySet<String>()) }
    LaunchedEffect(Unit) {
        attempt { api.people() }
            .onSuccess { found ->
                val have = recordings.map { row -> row.shares.map { it.id }.toSet() + setOfNotNull(row.uploader?.id) }.reduce { all, next -> all intersect next }
                people = found.filter { it.id !in have }.map { SelectOption(it.id, it.shown) }
            }
            .onFailure { problem = it.userMessage("The list of people didn't load.") }
    }
    RecordingDialog(
        title = "Share ${RecordingsText.whatFor(recordings.size)}",
        confirm = "Share",
        enabled = chosen.isNotEmpty(),
        onDismiss = onDismiss,
        onConfirm = {
            onDone(
                recordings.map { row ->
                    val have = row.shares.map { it.id }.toSet() + setOfNotNull(row.uploader?.id)
                    val fresh = chosen.filter { it !in have }
                    if (fresh.isEmpty()) row else api.share(row.id, ShareBody(fresh))
                },
            )
        },
    ) {
        Text(
            "They can open, play and download ${if (recordings.size == 1) "this recording" else "these recordings"}, nothing else. They are told at once.",
            color = MaterialTheme.field.muted,
            style = MaterialTheme.typography.bodyMedium,
        )
        problem?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
        if (problem == null) {
            SearchableMultiSelectField(
                label = "People",
                options = people.orEmpty(),
                selected = chosen,
                placeholder = if (people == null) "Loading…" else "Choose people",
                emptyMessage = "Nobody else to choose",
                enabled = people != null,
                onSelectedChange = { chosen = it },
            )
        }
    }
}

@Composable
internal fun RenameRecordingDialog(recording: Recording, onRename: suspend (String) -> Unit, onDismiss: () -> Unit) {
    var name by rememberSaveable(stateSaver = TextFieldValue.Saver) {
        mutableStateOf(TextFieldValue(recording.title, TextRange(recording.title.length)))
    }
    RecordingDialog(
        title = "Rename this recording",
        confirm = "Save",
        enabled = name.text.isNotBlank(),
        onDismiss = onDismiss,
        onConfirm = { onRename(name.text.trim()) },
    ) {
        Text("The file's own name stays: ${recording.originalFilename}", color = MaterialTheme.field.muted, style = MaterialTheme.typography.bodySmall)
        OutlinedTextField(
            value = name,
            onValueChange = { if (it.text.length <= 200) name = it },
            label = { Text("Name") },
            modifier = Modifier.fillMaxWidth().testTag("recordings.name"),
        )
    }
}

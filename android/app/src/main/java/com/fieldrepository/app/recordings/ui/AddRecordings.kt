package com.fieldrepository.app.recordings.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.UploadFile
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.fieldrepository.app.data.countNoun
import com.fieldrepository.app.explorer.data.ExplorerBytes
import com.fieldrepository.app.recordings.data.RecordingTray
import com.fieldrepository.app.recordings.data.TrayRow
import com.fieldrepository.app.transcript.data.SpokenLanguages
import com.fieldrepository.app.transcript.ui.SpokenLanguageDialog
import com.fieldrepository.app.ui.FieldCheckbox
import com.fieldrepository.app.ui.FieldCircularProgressIndicator
import com.fieldrepository.app.ui.OutboxUploadCard
import com.fieldrepository.app.ui.Text
import com.fieldrepository.app.ui.field

private const val CONSENT = "The people in these recordings agreed to be recorded and transcribed."

internal fun trayLine(row: TrayRow): String {
    row.refused?.let { return it }
    row.here?.let { here -> return "Already here as “${here.title}”${here.uploader?.let { ", from ${it.shown}" }.orEmpty()}" }
    row.twin?.let { return "The same file as $it" }
    if (row.soundOnly || row.soundTaken) return "Larger than 1 GB: only its sound is taken. Keep the video."
    if (row.path == null) return "Keeping it on this device"
    if (!row.checked) return "Checking whether it is here already"
    return ExplorerBytes.format(row.size).orEmpty()
}

internal fun startLabel(rows: List<TrayRow>): String {
    val chosen = rows.filter { it.chosen }
    val ready = chosen.count { it.ready }
    return if (ready < chosen.size) "Preparing $ready of ${chosen.size}" else "Transcribe ${chosen.size}"
}

@Composable
internal fun AddRecordingsCard(rows: List<TrayRow>, opening: Boolean, problem: String?, onSaved: () -> Unit) {
    val context = LocalContext.current
    val soundsSent by RecordingTray.soundsSent.collectAsStateWithLifecycle()
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        RecordingTray.add(context, uris)
    }
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        val label = when {
            opening -> "Opening…"
            rows.isEmpty() -> "Choose files or an archive"
            else -> "Add more"
        }
        val press = { pick.launch(arrayOf("*/*")) }
        val face = @Composable {
            if (opening) {
                FieldCircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
            } else {
                Icon(Icons.Filled.UploadFile, contentDescription = null, modifier = Modifier.size(18.dp))
            }
            Text(label, modifier = Modifier.padding(start = 8.dp))
        }
        val shape = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("recordings.choose")
        if (rows.isEmpty()) {
            Button(onClick = press, enabled = !opening, modifier = shape) { face() }
        } else {
            OutlinedButton(onClick = press, enabled = !opening, modifier = shape) { face() }
        }
        Text(
            "Sound or video, one file or many. ZIP, 7Z, RAR and TAR are opened here.",
            color = MaterialTheme.field.muted,
            style = MaterialTheme.typography.bodySmall,
        )
        problem?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium) }
        OutboxUploadCard(onSaved = onSaved)
        soundsSent?.let { Text(it, color = MaterialTheme.colorScheme.onSurface, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.testTag("recordings.sounds")) }
    }
}

@OptIn(ExperimentalLayoutApi::class)
internal fun LazyListScope.trayRows(rows: List<TrayRow>) {
    if (rows.isEmpty()) return
    val tickable = rows.filter { it.tickable }
    if (tickable.size > 1) {
        item(key = "tray.all") {
            val context = LocalContext.current
            val all = tickable.all { it.ticked }
            val chosen = tickable.filter { it.ticked }
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                TickLine(all, "All ${countNoun(tickable.size, "recording")}", tag = "recordings.all") { on ->
                    RecordingTray.edit(context, tickable.map { it.key }.toSet()) { it.copy(ticked = on) }
                }
                if (chosen.isNotEmpty()) {
                    val keys = chosen.map { it.key }.toSet()
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        LanguageChip(
                            value = chosen.map { it.language }.distinct().singleOrNull(),
                            name = "all ticked",
                            tag = "recordings.language.all",
                        ) { code -> RecordingTray.edit(context, keys) { it.copy(language = code) } }
                        val allPrivate = chosen.all { it.isPrivate }
                        PrivateChip(allPrivate, if (allPrivate) "All ticked are private" else "Make all ticked private", "recordings.private.all") { on ->
                            RecordingTray.edit(context, keys) { it.copy(isPrivate = on) }
                        }
                    }
                }
            }
        }
    }
    val left = rows.filterNot { it.chosen }
    if (left.size > 1) {
        item(key = "tray.left") {
            val context = LocalContext.current
            TextButton(
                onClick = { RecordingTray.remove(context, left.map { it.key }.toSet()) },
                modifier = Modifier.heightIn(min = 48.dp).testTag("recordings.left"),
            ) { Text("Take the ${left.size} unticked off the list") }
        }
    }
    items(rows, key = { "tray.${it.key}" }) { row ->
        val context = LocalContext.current
        Column(Modifier.fillMaxWidth().testTag("recordings.tray.row")) {
            Row(verticalAlignment = Alignment.Top) {
                FieldCheckbox(
                    checked = row.chosen,
                    onCheckedChange = { on -> RecordingTray.edit(context, setOf(row.key)) { it.copy(ticked = on) } },
                    enabled = row.tickable,
                    modifier = Modifier.semantics { contentDescription = row.name },
                )
                Column(Modifier.weight(1f).padding(top = 10.dp, bottom = 10.dp)) {
                    Text(
                        row.name,
                        color = if (row.refused == null) MaterialTheme.colorScheme.onSurface else MaterialTheme.field.muted,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.MiddleEllipsis,
                    )
                    Text(trayLine(row), color = MaterialTheme.field.muted, style = MaterialTheme.typography.bodySmall)
                    if (row.tickable) {
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            LanguageChip(row.language, row.name, "recordings.language") { code ->
                                RecordingTray.edit(context, setOf(row.key)) { it.copy(language = code) }
                            }
                            PrivateChip(row.isPrivate, "Private", "recordings.private", "Private, ${row.name}") { on ->
                                RecordingTray.edit(context, setOf(row.key)) { it.copy(isPrivate = on) }
                            }
                        }
                    }
                }
                IconButton(onClick = { RecordingTray.remove(context, setOf(row.key)) }) {
                    Icon(Icons.Filled.Close, contentDescription = "Take ${row.name} off the list", tint = MaterialTheme.field.muted)
                }
            }
            HorizontalDivider(color = MaterialTheme.field.hairline)
        }
    }
}

@Composable
private fun LanguageChip(value: String?, name: String, tag: String, onPick: (String) -> Unit) {
    var open by remember { mutableStateOf(false) }
    AssistChip(
        onClick = { open = true },
        label = { Text(value?.let(SpokenLanguages::label) ?: "Different languages", maxLines = 1, overflow = TextOverflow.Ellipsis) },
        trailingIcon = { Icon(Icons.Filled.ArrowDropDown, contentDescription = "Language of $name") },
        modifier = Modifier.testTag(tag),
    )
    if (open) {
        SpokenLanguageDialog(
            value = value ?: SpokenLanguages.AUTO,
            onPick = {
                open = false
                onPick(it)
            },
            onDismiss = { open = false },
        )
    }
}

@Composable
private fun PrivateChip(on: Boolean, label: String, tag: String, spoken: String = label, onChange: (Boolean) -> Unit) {
    FilterChip(
        selected = on,
        onClick = { onChange(!on) },
        label = { Text(label) },
        leadingIcon = if (on) {
            { Icon(Icons.Filled.Lock, contentDescription = null, modifier = Modifier.size(16.dp)) }
        } else {
            null
        },
        modifier = Modifier.testTag(tag).semantics { contentDescription = spoken },
    )
}

@Composable
internal fun TickLine(checked: Boolean, label: String, modifier: Modifier = Modifier, tag: String, onChange: (Boolean) -> Unit) {
    Row(
        modifier.fillMaxWidth().heightIn(min = 48.dp).toggleable(value = checked, role = Role.Checkbox, onValueChange = onChange).testTag(tag),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        FieldCheckbox(checked = checked, onCheckedChange = null)
        Text(label, color = MaterialTheme.colorScheme.onSurface, style = MaterialTheme.typography.bodyMedium)
    }
}

@Composable
internal fun StartBar(rows: List<TrayRow>, consent: Boolean, onConsent: (Boolean) -> Unit, sending: Boolean, onStart: () -> Unit) {
    val chosen = rows.filter { it.chosen }
    BottomBar {
        TickLine(consent, CONSENT, tag = "recordings.consent", onChange = onConsent)
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(
                listOfNotNull("${chosen.size} ticked", ExplorerBytes.format(chosen.sumOf { it.size ?: 0 })).joinToString(" · "),
                color = MaterialTheme.field.muted,
                style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.weight(1f),
            )
            Button(
                onClick = onStart,
                enabled = consent && !sending && chosen.isNotEmpty() && chosen.all { it.ready },
                modifier = Modifier.heightIn(min = 48.dp).testTag("recordings.start"),
            ) {
                Icon(Icons.Filled.Mic, contentDescription = null, modifier = Modifier.size(18.dp))
                Text(startLabel(rows), modifier = Modifier.padding(start = 8.dp))
            }
        }
    }
}

@Composable
internal fun BottomBar(content: @Composable () -> Unit) {
    Surface(color = MaterialTheme.colorScheme.surface, shadowElevation = 8.dp, shape = MaterialTheme.shapes.medium) {
        Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) { content() }
    }
}

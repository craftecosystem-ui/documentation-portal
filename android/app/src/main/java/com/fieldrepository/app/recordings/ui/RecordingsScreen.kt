package com.fieldrepository.app.recordings.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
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
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.fieldrepository.app.data.UserDto
import com.fieldrepository.app.data.attempt
import com.fieldrepository.app.data.countNoun
import com.fieldrepository.app.data.userMessage
import com.fieldrepository.app.explorer.ui.Segmented
import com.fieldrepository.app.recordings.data.Recording
import com.fieldrepository.app.recordings.data.RecordingPage
import com.fieldrepository.app.recordings.data.RecordingTray
import com.fieldrepository.app.recordings.data.RecordingsShown
import com.fieldrepository.app.recordings.data.RecordingsText
import com.fieldrepository.app.recordings.data.RetryBody
import com.fieldrepository.app.recordings.data.remove
import com.fieldrepository.app.recordings.portal.RecordingsPortal
import com.fieldrepository.app.transcript.portal.TranscriptPortal
import com.fieldrepository.app.ui.FieldCircularProgressIndicator
import com.fieldrepository.app.ui.SearchableSelectField
import com.fieldrepository.app.ui.SelectOption
import com.fieldrepository.app.ui.Text
import com.fieldrepository.app.ui.field
import com.fieldrepository.app.ui.rememberUploadStart
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private const val POLL_MS = 15_000L

private enum class OpenDialog { DOWNLOAD, LINK, SHARE }

@Stable
internal class RecordingsListState(start: RecordingsShown) {
    var shown by mutableStateOf(start)
    var typed by mutableStateOf("")
    var status by mutableStateOf("")
    var page by mutableIntStateOf(1)
    var found by mutableStateOf<RecordingPage?>(null)
    var problem by mutableStateOf<String?>(null)
    var reload by mutableIntStateOf(0)
    var picked by mutableStateOf<Map<String, Recording>>(emptyMap())
    val filtered: Boolean get() = typed.isNotBlank() || status.isNotEmpty()

    fun show(next: RecordingsShown) {
        if (next == shown) return
        shown = next
        page = 1
        found = null
        picked = emptyMap()
    }
}

@Composable
internal fun rememberRecordingsList(start: RecordingsShown): RecordingsListState {
    val context = LocalContext.current
    val state = remember { RecordingsListState(start) }
    LaunchedEffect(state.shown, state.typed, state.status, state.page, state.reload) {
        if (state.typed.isNotBlank()) delay(300)
        attempt {
            RecordingsPortal.api(context).list(state.shown.wire, state.typed.trim().ifEmpty { null }, state.status.ifEmpty { null }, state.page)
        }.onSuccess { page ->
            state.found = page
            state.problem = null
        }.onFailure { state.problem = it.userMessage("The recordings didn't load.") }
    }
    val moving = state.shown != RecordingsShown.BIN && state.found?.items.orEmpty().any(::waitsForTranscript)
    LaunchedEffect(moving, state.reload) {
        if (moving) {
            delay(POLL_MS)
            state.reload++
        }
    }
    return state
}

internal fun LazyListScope.recordingRows(state: RecordingsListState, links: RecordingLinks?, onOpen: (String) -> Unit) {
    state.problem?.let { problem ->
        item(key = "list.problem") {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(problem, color = MaterialTheme.colorScheme.error, modifier = Modifier.weight(1f))
                TextButton(onClick = { state.reload++ }) { Text("Try now") }
            }
        }
    }
    val page = state.found
    if (page == null) {
        if (state.problem == null) item(key = "list.loading") { FieldCircularProgressIndicator() }
        return
    }
    if (page.items.isEmpty()) {
        item(key = "list.empty") {
            Column(Modifier.padding(vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(if (state.filtered) "Nothing matches" else state.shown.emptyTitle, color = MaterialTheme.colorScheme.onSurface, style = MaterialTheme.typography.titleMedium)
                Text(if (state.filtered) "Try other words or another status." else state.shown.emptyBody, color = MaterialTheme.field.muted)
            }
        }
        return
    }
    items(page.items, key = { "recording.${it.id}" }) { recording ->
        val context = LocalContext.current
        val scope = rememberCoroutineScope()
        fun act(work: suspend () -> Unit) {
            scope.launch {
                attempt { work() }
                    .onSuccess { state.reload++ }
                    .onFailure { state.problem = it.userMessage(DID_NOT_WORK) }
            }
        }
        var erasing by remember { mutableStateOf(false) }
        if (erasing) {
            RecordingDialog(
                title = "Delete this recording for good?",
                confirm = "Delete for good",
                destructive = true,
                onDismiss = { erasing = false },
                onConfirm = {
                    RecordingsPortal.api(context).remove(recording.id, forGood = true)
                    erasing = false
                    state.reload++
                },
            ) { Text(RecordingsText.deleteForGoodQuestion(recording)) }
        }
        RecordingRow(
            recording = recording,
            shown = state.shown,
            links = links,
            ticked = recording.id in state.picked,
            onTick = { on ->
                if (!on) state.picked -= recording.id
                else if (state.picked.size < RecordingsText.AT_ONCE) state.picked += recording.id to recording
            },
            onOpen = { onOpen(recording.id) },
            onDeleteForGood = { erasing = true },
            onRestore = { act { RecordingsPortal.api(context).restore(recording.id) } },
            onRetry = { act { TranscriptPortal.backend(context).retry(recording.id) } },
        )
    }
    item(key = "list.pages") { PageRow(state) }
}

@Composable
private fun PageRow(state: RecordingsListState) {
    val page = state.found?.takeIf { it.pages > 1 } ?: return
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
        TextButton(enabled = page.page > 1, onClick = { state.page = page.page - 1 }) { Text("Previous") }
        Text("Page ${page.page} of ${page.pages}", color = MaterialTheme.field.muted, style = MaterialTheme.typography.bodySmall)
        TextButton(enabled = page.page < page.pages, onClick = { state.page = page.page + 1 }) { Text("Next") }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RecordingsScreen(user: UserDto, links: RecordingLinks, onBack: () -> Unit, onOpen: (String) -> Unit, onMessage: (String) -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val tray by RecordingTray.rows.collectAsStateWithLifecycle()
    val opening by RecordingTray.opening.collectAsStateWithLifecycle()
    val trayProblem by RecordingTray.problem.collectAsStateWithLifecycle()
    val beginUploads = rememberUploadStart()
    var consent by rememberSaveable { mutableStateOf(true) }
    var dialog by remember { mutableStateOf<OpenDialog?>(null) }
    val list = rememberRecordingsList(RecordingsShown.MINE)
    val right = user.mayTranscribeRecordings
    val picked = list.picked.values.toList()
    LaunchedEffect(user.id) { RecordingTray.open(context) }

    fun done() {
        dialog = null
        list.picked = emptyMap()
        list.reload++
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(RecordingsText.TITLE, display = true) },
                navigationIcon = {
                    IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back") }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background),
            )
        },
        bottomBar = {
            if (picked.isNotEmpty()) {
                SelectionBar(
                    picked = picked,
                    onClear = { list.picked = emptyMap() },
                    onDownload = { dialog = OpenDialog.DOWNLOAD },
                    onShare = { dialog = OpenDialog.SHARE },
                    onLink = { dialog = OpenDialog.LINK },
                )
            } else if (right && tray.any { it.tickable }) {
                StartBar(tray, consent, { consent = it }, sending = opening > 0) {
                    beginUploads()
                    RecordingTray.send(context)
                }
            }
        },
    ) { padding ->
        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(padding).testTag("recordings.page"),
            contentPadding = PaddingValues(top = 8.dp, bottom = 16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            item(key = "about") { Text(RecordingsText.ABOUT, color = MaterialTheme.field.muted, style = MaterialTheme.typography.bodyMedium) }
            if (!right) {
                item(key = "no.right") { Text(RecordingsText.NO_RIGHT, color = MaterialTheme.colorScheme.onSurface) }
                return@LazyColumn
            }
            item(key = "add") { AddRecordingsCard(tray, opening > 0, trayProblem) { list.reload++ } }
            trayRows(tray)
            item(key = "list.filters") {
                Column(Modifier.padding(top = 12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Segmented(
                        options = listOf(RecordingsShown.MINE, RecordingsShown.ALL, RecordingsShown.BIN).map { it.name to it.label },
                        value = list.shown.name,
                        tag = "recordings",
                        onPick = { list.show(RecordingsShown.valueOf(it)) },
                    )
                    OutlinedTextField(
                        value = list.typed,
                        onValueChange = {
                            list.typed = it
                            list.page = 1
                        },
                        singleLine = true,
                        label = { Text(if (list.shown == RecordingsShown.ALL) "Search by name, uploader or what was said" else "Search by name or what was said") },
                        modifier = Modifier.fillMaxWidth().testTag("recordings.search"),
                    )
                    Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        SearchableSelectField(
                            label = "Status",
                            options = RecordingsText.STATES.map { (value, label) -> SelectOption(value, label) },
                            selectedValue = list.status,
                            modifier = Modifier.weight(1f),
                            includeNone = false,
                            onSelect = {
                                list.status = it
                                list.page = 1
                            },
                        )
                        if (list.status == "failed" && list.found?.items?.isNotEmpty() == true) {
                            TextButton(
                                modifier = Modifier.testTag("recordings.retry.all"),
                                onClick = {
                                    scope.launch {
                                        attempt { RecordingsPortal.api(context).retryFailed(RetryBody(list.shown.wire)) }
                                            .onSuccess {
                                                onMessage("${countNoun(it.count, "recording")} tried again")
                                                list.reload++
                                            }
                                            .onFailure { list.problem = it.userMessage(DID_NOT_WORK) }
                                    }
                                },
                            ) { Text("Try all failed again") }
                        }
                    }
                }
            }
            recordingRows(list, links, onOpen)
        }
    }
    when (dialog) {
        OpenDialog.DOWNLOAD -> DownloadRecordingsDialog(picked, onMessage) { dialog = null }
        OpenDialog.LINK -> LinkRecordingsDialog(picked, links, { done() }) { dialog = null }
        OpenDialog.SHARE -> ShareRecordingsDialog(picked, { done() }) { dialog = null }
        null -> Unit
    }
}

@Composable
private fun SelectionBar(picked: List<Recording>, onClear: () -> Unit, onDownload: () -> Unit, onShare: () -> Unit, onLink: () -> Unit) {
    BottomBar {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(RecordingsText.selected(picked.size), color = MaterialTheme.colorScheme.onSurface, modifier = Modifier.weight(1f))
            TextButton(onClick = onClear) { Text("Clear") }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            TextButton(onClick = onDownload, modifier = Modifier.testTag("recordings.bar.download")) { Text("Download") }
            TextButton(onClick = onShare, enabled = picked.all { !it.isPrivate || it.mayChange }, modifier = Modifier.testTag("recordings.bar.share")) { Text("Share") }
            TextButton(onClick = onLink, enabled = picked.all { it.mayChange }, modifier = Modifier.testTag("recordings.bar.link")) { Text("Link to a record") }
        }
    }
}

@Composable
fun SharedRecordings(onOpen: (String) -> Unit, modifier: Modifier = Modifier) {
    val state = rememberRecordingsList(RecordingsShown.SHARED)
    val rows = state.found?.items.orEmpty()
    if (rows.isEmpty()) return
    Column(modifier.fillMaxWidth().testTag("recordings.shared"), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("Recordings shared with you", display = true, style = MaterialTheme.typography.titleLarge, color = MaterialTheme.colorScheme.onBackground)
        rows.forEach { recording ->
            RecordingRow(recording, RecordingsShown.SHARED, null, onOpen = { onOpen(recording.id) })
        }
        PageRow(state)
    }
}

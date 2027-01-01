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
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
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
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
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
import com.fieldrepository.app.ui.uploadStarter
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
    var refusal by mutableStateOf<String?>(null)
    var reload by mutableIntStateOf(0)
    var picked by mutableStateOf<Map<String, Recording>>(emptyMap())
    var turned by mutableStateOf(false)
    val filtered: Boolean get() = typed.isNotBlank() || status.isNotEmpty()

    fun turn(to: Int) {
        page = to
        turned = true
    }

    fun show(next: RecordingsShown) {
        if (next == shown) return
        shown = next
        page = 1
        found = null
        picked = emptyMap()
        refusal = null
    }

    fun tick(recording: Recording, on: Boolean) {
        if (!on) picked -= recording.id
        else if (picked.size < RecordingsText.AT_ONCE) picked += recording.id to recording
    }

    fun done() {
        picked = emptyMap()
        refusal = null
        reload++
    }

    suspend fun act(work: suspend () -> Unit) {
        refusal = null
        attempt { work() }.onSuccess { reload++ }.onFailure { refusal = it.userMessage(DID_NOT_WORK) }
    }

    fun leftForOne() {
        picked = emptyMap()
        refusal = null
        problem = null
    }

    fun clear() {
        leftForOne()
        shown = RecordingsShown.MINE
        typed = ""
        status = ""
        page = 1
        found = null
    }

    companion object {
        val Saver: Saver<RecordingsListState, Any> = listSaver(
            save = { listOf(it.shown.name, it.typed, it.status, it.page.toString()) },
            restore = { (shown, typed, status, page) ->
                RecordingsListState(RecordingsShown.valueOf(shown)).also {
                    it.typed = typed
                    it.status = status
                    it.page = page.toInt()
                }
            },
        )
    }
}

@Composable
internal fun rememberRecordingsPlace(userId: String): RecordingsListState =
    rememberSaveable(userId, saver = RecordingsListState.Saver) { RecordingsListState(RecordingsShown.MINE) }

@Composable
private fun LoadRecordings(state: RecordingsListState) {
    val context = LocalContext.current
    LaunchedEffect(state.shown, state.typed, state.status, state.page, state.reload) {
        if (state.typed.isNotBlank()) delay(300)
        attempt {
            RecordingsPortal.api(context).list(state.shown.wire, state.typed.trim().ifEmpty { null }, state.status.ifEmpty { null }, state.page)
        }.onSuccess { page ->
            state.found = page
            val fresh = page.items.associateBy { it.id }
            state.picked = state.picked.mapValues { (id, old) -> fresh[id] ?: old }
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
}

internal fun LazyListScope.recordingRows(state: RecordingsListState, links: RecordingLinks, onOpen: (String) -> Unit) {
    if (state.problem != null || state.refusal != null) item(key = "list.problem") { ListProblems(state) }
    val page = state.found
    if (page == null) {
        if (state.problem == null) item(key = "list.loading") { FieldCircularProgressIndicator() }
        return
    }
    if (page.items.isEmpty()) {
        item(key = "list.empty") { NothingHere(state) }
        return
    }
    items(page.items, key = { "recording.${it.id}" }) { RecordingItem(state, it, links, onOpen) }
    item(key = "list.pages") { PageRow(state) }
}

@Composable
private fun ListProblems(state: RecordingsListState) {
    Column(Modifier.fillMaxWidth()) {
        state.refusal?.let { Text(it, color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(vertical = 8.dp).testTag("recordings.refusal")) }
        state.problem?.let { problem ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(problem, color = MaterialTheme.colorScheme.error, modifier = Modifier.weight(1f))
                TextButton(onClick = { state.reload++ }) { Text("Try now") }
            }
        }
    }
}

@Composable
private fun NothingHere(state: RecordingsListState) {
    Column(Modifier.padding(vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(if (state.filtered) "Nothing matches" else state.shown.emptyTitle, color = MaterialTheme.colorScheme.onSurface, style = MaterialTheme.typography.titleMedium)
        Text(if (state.filtered) "Try other words or another status." else state.shown.emptyBody, color = MaterialTheme.field.muted)
    }
}

@Composable
private fun RecordingItem(state: RecordingsListState, recording: Recording, links: RecordingLinks, onOpen: (String) -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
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
        onTick = { state.tick(recording, it) },
        onOpen = { onOpen(recording.id) },
        onDeleteForGood = { erasing = true },
        onRestore = { scope.launch { state.act { RecordingsPortal.api(context).restore(recording.id) } } },
        onRetry = { scope.launch { state.act { TranscriptPortal.backend(context).retry(recording.id) } } },
    )
}

@Composable
private fun ListFilters(state: RecordingsListState, onMessage: (String) -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    OutlinedTextField(
        value = state.typed,
        onValueChange = {
            state.typed = it
            state.page = 1
        },
        singleLine = true,
        label = { Text(if (state.shown == RecordingsShown.ALL) "Search by name, uploader or what was said" else "Search by name or what was said") },
        modifier = Modifier.fillMaxWidth().testTag("recordings.search"),
    )
    Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        SearchableSelectField(
            label = "Status",
            options = RecordingsText.STATES.map { (value, label) -> SelectOption(value, label) },
            selectedValue = state.status,
            modifier = Modifier.weight(1f),
            includeNone = false,
            onSelect = {
                state.status = it
                state.page = 1
            },
        )
        val own = state.shown == RecordingsShown.MINE || state.shown == RecordingsShown.ALL
        if (own && state.status == "failed" && state.found?.items.orEmpty().any { failed(it) && it.mayChange }) {
            TextButton(
                modifier = Modifier.testTag("recordings.retry.all"),
                onClick = {
                    scope.launch {
                        state.act {
                            val again = RecordingsPortal.api(context).retryFailed(RetryBody(state.shown.wire))
                            onMessage("${countNoun(again.count, "recording")} tried again")
                        }
                    }
                },
            ) { Text("Try all failed again") }
        }
    }
}

@Composable
private fun PickedDialog(dialog: OpenDialog?, state: RecordingsListState, links: RecordingLinks, onMessage: (String) -> Unit, onClose: () -> Unit) {
    val picked = state.picked.values.toList()
    when (dialog) {
        OpenDialog.DOWNLOAD -> DownloadRecordingsDialog(picked, onMessage, onClose)
        OpenDialog.LINK -> LinkRecordingsDialog(picked, links, { onClose(); state.done() }, onClose)
        OpenDialog.SHARE -> ShareRecordingsDialog(picked, { onClose(); state.done() }, onClose)
        null -> Unit
    }
}

@Composable
private fun PageRow(state: RecordingsListState) {
    val page = state.found?.takeIf { it.pages > 1 } ?: return
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
        TextButton(enabled = page.page > 1, onClick = { state.turn(page.page - 1) }) { Text("Previous") }
        Text("Page ${page.page} of ${page.pages}", color = MaterialTheme.field.muted, style = MaterialTheme.typography.bodySmall)
        TextButton(enabled = page.page < page.pages, onClick = { state.turn(page.page + 1) }) { Text("Next") }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun RecordingsScreen(user: UserDto, list: RecordingsListState, links: RecordingLinks, onBack: () -> Unit, onOpen: (String) -> Unit, onMessage: (String) -> Unit) {
    val context = LocalContext.current
    val tray by RecordingTray.rows.collectAsStateWithLifecycle()
    val opening by RecordingTray.opening.collectAsStateWithLifecycle()
    val trayProblem by RecordingTray.problem.collectAsStateWithLifecycle()
    val beginUploads = uploadStarter()
    var consent by rememberSaveable { mutableStateOf(true) }
    var dialog by remember { mutableStateOf<OpenDialog?>(null) }
    LoadRecordings(list)
    val right = user.mayTranscribeRecordings
    val picked = list.picked.values.toList()
    LaunchedEffect(user.id) { RecordingTray.open(context) }
    val place = rememberLazyListState()
    LaunchedEffect(list.found) {
        val found = list.found?.takeIf { list.turned && it.page == list.page } ?: return@LaunchedEffect
        withFrameNanos { }
        place.scrollToItem((place.layoutInfo.totalItemsCount - found.items.size - 2).coerceAtLeast(0))
        list.turned = false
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
            state = place,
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
                    ListFilters(list, onMessage)
                }
            }
            recordingRows(list, links) {
                list.leftForOne()
                onOpen(it)
            }
        }
    }
    PickedDialog(dialog, list, links, onMessage) { dialog = null }
}

@Composable
private fun SelectionBar(picked: List<Recording>, onClear: () -> Unit, onDownload: () -> Unit, onShare: (() -> Unit)?, onLink: (() -> Unit)?) {
    BottomBar {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(RecordingsText.selected(picked.size), color = MaterialTheme.colorScheme.onSurface, modifier = Modifier.weight(1f))
            TextButton(onClick = onClear) { Text("Clear") }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            TextButton(onClick = onDownload, modifier = Modifier.testTag("recordings.bar.download")) { Text("Download") }
            onShare?.let { share ->
                TextButton(onClick = share, enabled = picked.all { !it.isPrivate || it.mayChange }, modifier = Modifier.testTag("recordings.bar.share")) { Text("Share") }
            }
            onLink?.let { link ->
                TextButton(onClick = link, enabled = RecordingsText.linkable(picked), modifier = Modifier.testTag("recordings.bar.link")) { Text("Link to a record") }
            }
        }
    }
}

@Composable
fun SharedRecordings(links: RecordingLinks, onOpen: (String) -> Unit, onMessage: (String) -> Unit, modifier: Modifier = Modifier) {
    val state = remember { RecordingsListState(RecordingsShown.SHARED) }
    LoadRecordings(state)
    val page = state.found
    val rows = page?.items.orEmpty()
    val picked = state.picked.values.toList()
    var seen by rememberSaveable { mutableStateOf(false) }
    var dialog by remember { mutableStateOf<OpenDialog?>(null) }
    LaunchedEffect(rows.isNotEmpty()) { if (rows.isNotEmpty()) seen = true }
    val heading = remember { BringIntoViewRequester() }
    val room = with(LocalDensity.current) { 96.dp.toPx() }
    LaunchedEffect(page) {
        if (!state.turned || page?.page != state.page) return@LaunchedEffect
        withFrameNanos { }
        heading.bringIntoView(Rect(0f, -room, 1f, room))
        state.turned = false
    }
    if (!seen && rows.isEmpty()) return
    Column(modifier.fillMaxWidth().testTag("recordings.shared"), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
            "Recordings shared with you",
            display = true,
            style = MaterialTheme.typography.titleLarge,
            color = MaterialTheme.colorScheme.onBackground,
            modifier = Modifier.bringIntoViewRequester(heading),
        )
        ListFilters(state, onMessage)
        if (picked.isNotEmpty()) {
            SelectionBar(
                picked = picked,
                onClear = { state.picked = emptyMap() },
                onDownload = { dialog = OpenDialog.DOWNLOAD },
                onShare = null,
                onLink = if (RecordingsText.linkable(picked)) ({ dialog = OpenDialog.LINK }) else null,
            )
        }
        if (state.problem != null || state.refusal != null) ListProblems(state)
        if (page != null && rows.isEmpty()) NothingHere(state)
        rows.forEach { recording -> key(recording.id) { RecordingItem(state, recording, links, onOpen) } }
        PageRow(state)
    }
    PickedDialog(dialog, state, links, onMessage) { dialog = null }
}

package com.fieldrepository.app.themes.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.FindInPage
import androidx.compose.material.icons.filled.GridOn
import androidx.compose.material3.AssistChip
import androidx.compose.material3.AssistChipDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.fieldrepository.app.data.attempt
import com.fieldrepository.app.themes.data.CodebookDetail
import com.fieldrepository.app.themes.data.SuggestionRun
import com.fieldrepository.app.themes.data.ThemeOut
import com.fieldrepository.app.themes.data.ThemesClient
import com.fieldrepository.app.themes.data.ThemesExport
import com.fieldrepository.app.themes.data.ThemesText
import com.fieldrepository.app.themes.data.themesMessage
import com.fieldrepository.app.themes.data.themesRefusal
import com.fieldrepository.app.themes.data.sentence
import com.fieldrepository.app.ui.ActionRow
import com.fieldrepository.app.ui.FieldCircularProgressIndicator
import com.fieldrepository.app.ui.Text
import com.fieldrepository.app.ui.field
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private enum class CodebookTab { THEMES, REVIEW, ANSWERS }

private val RUNNING = setOf("QUEUED", "RUNNING")

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ThemeCodebookScreen(
    codebookId: String,
    onOpenMatrix: () -> Unit,
    onMessage: (String) -> Unit,
    onError: (String) -> Unit,
    onBack: (() -> Unit)? = null,
) {
    val context = LocalContext.current
    val api = remember { ThemesClient.of(context) }
    val scope = rememberCoroutineScope()
    var detail by remember(codebookId) { mutableStateOf<CodebookDetail?>(null) }
    var failed by remember(codebookId) { mutableStateOf<String?>(null) }
    var gone by remember(codebookId) { mutableStateOf(false) }
    var pollRound by remember(codebookId) { mutableIntStateOf(0) }
    var checking by remember(codebookId) { mutableStateOf(false) }
    var reload by remember { mutableIntStateOf(0) }
    var reviewKey by remember { mutableIntStateOf(0) }
    var tab by rememberSaveable { mutableStateOf(CodebookTab.THEMES) }
    var editingCodebook by remember { mutableStateOf(false) }
    var themeEditor by remember { mutableStateOf<ThemeEditorTarget?>(null) }
    var suggesting by remember { mutableStateOf(false) }
    var exportMenu by remember { mutableStateOf(false) }
    var exporting by remember { mutableStateOf(false) }
    var run by remember(codebookId) { mutableStateOf<SuggestionRun?>(null) }
    var runSlow by remember(codebookId) { mutableStateOf(false) }
    var openMedia by remember { mutableStateOf<RecordingAt?>(null) }

    LaunchedEffect(codebookId, reload) {
        attempt { api.codebook(codebookId) }
            .onSuccess { loaded ->
                detail = loaded
                failed = null
                gone = false
                if (run == null) run = loaded.recentRuns.firstOrNull { it.status in RUNNING }
            }
            .onFailure { failure ->
                val refusal = failure.themesRefusal(ThemesText.codebookFailed)
                gone = refusal.status in setOf(403, 404)
                failed = refusal.sentence()
            }
    }

    val runId = run?.takeIf { it.status in RUNNING }?.id
    LaunchedEffect(runId, pollRound) {
        val id = runId ?: return@LaunchedEffect
        runSlow = false
        var waited = 0L
        var now = pollRound > 0
        while (true) {
            if (!now) {
                delay(ThemesText.pollMs)
                waited += ThemesText.pollMs
            }
            now = false
            val latest = attempt { api.suggestionRun(id) }.getOrNull()
            checking = false
            if (latest != null) run = latest
            if (latest != null && latest.status !in RUNNING) {
                reload++
                reviewKey++
                break
            }
            if (waited >= ThemesText.pollLimitMs) {
                runSlow = true
                break
            }
        }
    }

    val book = detail
    val error = failed
    if (book == null) {
        Column(Modifier.fillMaxWidth()) {
            when {
                error != null && gone && onBack != null -> FailedBlock(error, ThemesText.backToThemes, onBack)
                error != null -> FailedBlock(error) { reload++ }
                else -> Loading()
            }
        }
        return
    }

    val suggestedTotal = book.themes.filter { !it.retired }.sumOf { it.counts.suggested }
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        ScreenHeading(book.title, book.description)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp), itemVerticalAlignment = Alignment.CenterVertically) {
            Text(book.scopeLabel, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.field.muted)
            book.seedQuestionnaire?.let { seed ->
                Text("· ${seed.title}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.field.muted)
            }
            if (book.archived) Pill(ThemesText.archived)
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            if (book.suggestionsEnabled && !book.archived) {
                AssistChip(
                    onClick = { suggesting = true },
                    enabled = runId == null,
                    label = { Text(ThemesText.suggestTags) },
                    leadingIcon = { Icon(Icons.Filled.FindInPage, contentDescription = null, Modifier.size(AssistChipDefaults.IconSize)) },
                )
            }
            AssistChip(
                onClick = onOpenMatrix,
                label = { Text(ThemesText.matrix) },
                leadingIcon = { Icon(Icons.Filled.GridOn, contentDescription = null, Modifier.size(AssistChipDefaults.IconSize)) },
            )
            Box {
                AssistChip(
                    onClick = { exportMenu = true },
                    enabled = !exporting,
                    label = { Text(ThemesText.export) },
                    leadingIcon = {
                        if (exporting) FieldCircularProgressIndicator(Modifier.size(AssistChipDefaults.IconSize))
                        else Icon(Icons.Filled.Download, contentDescription = null, Modifier.size(AssistChipDefaults.IconSize))
                    },
                )
                DropdownMenu(expanded = exportMenu, onDismissRequest = { exportMenu = false }) {
                    listOf(ThemesExport.XLSX to ThemesText.exportXlsx, ThemesExport.CSV to ThemesText.exportCsv).forEach { (format, label) ->
                        DropdownMenuItem(
                            text = { Text(label) },
                            onClick = {
                                exportMenu = false
                                exporting = true
                                scope.launch {
                                    attempt { ThemesExport.save(context, api, book, format) }
                                        .onSuccess { onMessage(ThemesText.downloaded) }
                                        .onFailure { onError(it.themesMessage(ThemesText.exportFailed)) }
                                    exporting = false
                                }
                            },
                        )
                    }
                }
            }
            if (book.canEdit) {
                AssistChip(
                    onClick = { editingCodebook = true },
                    label = { Text(ThemesText.edit) },
                    leadingIcon = { Icon(Icons.Filled.Edit, contentDescription = null, Modifier.size(AssistChipDefaults.IconSize)) },
                )
            }
        }

        run?.let { current ->
            RunBanner(
                run = current,
                slow = runSlow,
                checking = checking,
                onCheck = {
                    checking = true
                    pollRound++
                },
                onReview = {
                    tab = CodebookTab.REVIEW
                    reviewKey++
                    run = null
                },
            )
        }

        PrimaryTabRow(selectedTabIndex = tab.ordinal) {
            CodebookTab.entries.forEach { t ->
                Tab(
                    selected = tab == t,
                    onClick = { tab = t },
                    text = {
                        Text(
                            when (t) {
                                CodebookTab.THEMES -> ThemesText.tabThemes
                                CodebookTab.REVIEW -> ThemesText.reviewCount(suggestedTotal)
                                CodebookTab.ANSWERS -> ThemesText.tabAnswers
                            }
                        )
                    },
                )
            }
        }

        when (tab) {
            CodebookTab.THEMES -> ThemeListTab(
                themes = book.themes,
                canEdit = book.canEdit && !book.archived,
                onAdd = { themeEditor = ThemeEditorTarget(null) },
                onEdit = { theme -> themeEditor = ThemeEditorTarget(theme) },
            )
            CodebookTab.REVIEW -> ThemeReviewTab(
                api = api,
                codebookId = book.id,
                refreshKey = reviewKey,
                onOpenRecording = { openMedia = it },
                onDecided = { reload++ },
                onError = onError,
            )
            CodebookTab.ANSWERS -> ThemeAnswersTab(
                api = api,
                codebookId = book.id,
                themes = book.themes.filter { !it.retired },
                canTag = !book.archived,
                onChanged = { reload++ },
                onMessage = onMessage,
                onError = onError,
            )
        }
    }

    if (editingCodebook) {
        CodebookEditorSheet(
            api = api,
            book = book,
            onDismiss = { editingCodebook = false },
            onSaved = { saved -> editingCodebook = false; detail = saved },
            onStale = { editingCodebook = false; reload++ },
        )
    }
    themeEditor?.let { target ->
        ThemeEditorSheet(
            api = api,
            codebookId = book.id,
            theme = target.theme,
            themes = book.themes,
            palette = book.palette,
            onDismiss = { themeEditor = null },
            onSaved = { themeEditor = null; reload++ },
        )
    }
    if (suggesting) {
        SuggestSheet(
            api = api,
            codebookId = book.id,
            onDismiss = { suggesting = false },
            onStarted = { started -> suggesting = false; runSlow = false; run = started },
        )
    }
    openMedia?.let { target -> RecordingPlayer(target, onDismiss = { openMedia = null }) }
}

internal data class ThemeEditorTarget(val theme: ThemeOut?)

@Composable
private fun RunBanner(run: SuggestionRun, slow: Boolean, checking: Boolean, onCheck: () -> Unit, onReview: () -> Unit) {
    val working = run.status in RUNNING
    Surface(
        color = MaterialTheme.colorScheme.surfaceVariant,
        shape = MaterialTheme.shapes.medium,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            when {
                working && !slow -> Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    FieldCircularProgressIndicator(Modifier.size(18.dp))
                    Text(ThemesText.findingPassages, style = MaterialTheme.typography.bodyMedium)
                }
                working -> {
                    Text(ThemesText.stillFinding, style = MaterialTheme.typography.bodyMedium)
                    ActionRow { OutlinedButton(onClick = onCheck, enabled = !checking) { Text(if (checking) ThemesText.checking else ThemesText.checkAgain) } }
                }
                run.status == "FAILED" -> Text(
                    run.error?.takeIf { it.isNotBlank() } ?: ThemesText.suggestFailed,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.error,
                )
                else -> {
                    Text(ThemesText.suggestionsToReview(run.suggested), style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
                    if (run.withheld > 0) {
                        Text(ThemesText.stayedOnServer(run.withheld), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.field.muted)
                    }
                    if (run.skipped > 0) {
                        Text(ThemesText.skipped(run.skipped), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.field.muted)
                    }
                    ActionRow { OutlinedButton(onClick = onReview) { Text(ThemesText.review) } }
                }
            }
        }
    }
}

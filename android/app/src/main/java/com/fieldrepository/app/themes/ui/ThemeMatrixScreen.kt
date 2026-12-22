package com.fieldrepository.app.themes.ui

import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.fieldrepository.app.data.attempt
import com.fieldrepository.app.themes.data.MatrixCell
import com.fieldrepository.app.themes.data.MatrixQuote
import com.fieldrepository.app.themes.data.MatrixRow
import com.fieldrepository.app.themes.data.MatrixTheme
import com.fieldrepository.app.themes.data.ThemeMatrix
import com.fieldrepository.app.themes.data.ThemesApi
import com.fieldrepository.app.themes.data.ThemesClient
import com.fieldrepository.app.themes.data.ThemesText
import com.fieldrepository.app.themes.data.themesMessage
import com.fieldrepository.app.transcript.ui.TranscriptDialog
import com.fieldrepository.app.ui.Text
import com.fieldrepository.app.ui.field
import kotlinx.coroutines.launch

private val ROW_HEAD = 148.dp
private val CELL = 96.dp

private data class OpenCell(val row: MatrixRow, val theme: MatrixTheme, val cell: MatrixCell)

@Composable
fun ThemeMatrixScreen(codebookId: String, onOpenInterview: (String) -> Unit, onError: (String) -> Unit) {
    val context = LocalContext.current
    val api = remember { ThemesClient.of(context) }
    val scope = rememberCoroutineScope()
    var title by remember(codebookId) { mutableStateOf<String?>(null) }
    var matrix by remember(codebookId) { mutableStateOf<ThemeMatrix?>(null) }
    var rows by remember(codebookId) { mutableStateOf<List<MatrixRow>>(emptyList()) }
    var next by remember(codebookId) { mutableStateOf<String?>(null) }
    var failed by remember(codebookId) { mutableStateOf<String?>(null) }
    var more by remember { mutableStateOf(false) }
    var reload by remember { mutableIntStateOf(0) }
    var open by remember { mutableStateOf<OpenCell?>(null) }
    var openMedia by remember { mutableStateOf<RecordingAt?>(null) }
    var openTranscript by remember { mutableStateOf<String?>(null) }
    val across = rememberScrollState()

    LaunchedEffect(codebookId) {
        title = attempt { api.codebook(codebookId).title }.getOrNull()
    }
    LaunchedEffect(codebookId, reload) {
        failed = null
        attempt { api.matrix(codebookId) }
            .onSuccess { loaded -> matrix = loaded; rows = loaded.rows; next = loaded.nextCursor }
            .onFailure { failed = it.themesMessage(ThemesText.matrixFailed) }
    }

    fun openRow(row: MatrixRow) {
        val interview = row.interviewId
        val media = row.mediaId
        when {
            interview != null -> onOpenInterview(interview)
            media != null -> openTranscript = media
        }
    }

    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        ScreenHeading(ThemesText.matrixTitle, title)
        val loaded = matrix
        val error = failed
        when {
            error != null && loaded == null -> FailedBlock(error) { reload++ }
            loaded == null -> Loading()
            rows.isEmpty() || loaded.themes.isEmpty() -> EmptyBlock(ThemesText.matrixEmpty, ThemesText.matrixEmptyHint)
            else -> {
                val peak = rows.maxOf { row -> row.cells.values.maxOfOrNull { it.accepted } ?: 0 }.coerceAtLeast(1)
                Column(Modifier.fillMaxWidth()) {
                    HeaderRow(loaded.themes, across)
                    rows.forEach { row ->
                        key(row.key.ifBlank { row.interviewId ?: row.mediaId ?: row.title }) {
                            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                            DataRow(
                                row = row,
                                themes = loaded.themes,
                                peak = peak,
                                across = across,
                                onOpenRow = { openRow(row) },
                                onOpenCell = { theme, cell -> open = OpenCell(row, theme, cell) },
                            )
                        }
                    }
                }
                Text(ThemesText.shownOf(rows.size, loaded.rowCount), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.field.muted)
                next?.let { cursor ->
                    ShowMore(more) {
                        more = true
                        scope.launch {
                            attempt { api.matrix(codebookId, cursor) }
                                .onSuccess { page ->
                                    val seen = rows.map { it.key }.toSet()
                                    rows = rows + page.rows.filterNot { it.key.isNotBlank() && it.key in seen }
                                    next = page.nextCursor
                                }
                                .onFailure { onError(it.themesMessage(ThemesText.matrixFailed)) }
                            more = false
                        }
                    }
                }
            }
        }
    }

    open?.let { target ->
        CellSheet(
            api = api,
            codebookId = codebookId,
            target = target,
            onOpenRecording = { openMedia = it },
            onDismiss = { open = null },
        )
    }
    openMedia?.let { target -> RecordingPlayer(target, onDismiss = { openMedia = null }) }
    openTranscript?.let { mediaId -> TranscriptDialog(mediaId = mediaId, audio = null, onDismiss = { openTranscript = null }) }
}

@Composable
private fun HeaderRow(themes: List<MatrixTheme>, across: ScrollState) {
    Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min)) {
        Box(Modifier.width(ROW_HEAD))
        Row(Modifier.weight(1f).horizontalScroll(across)) {
            themes.forEach { theme ->
                key(theme.id) {
                    Column(
                        Modifier.width(CELL).padding(horizontal = 6.dp, vertical = 8.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        ColourDot(theme.colour, 10.dp)
                        Text(
                            theme.name,
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 3,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(ThemesText.totalTagged(theme.total), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.field.muted)
                    }
                }
            }
        }
    }
}

@Composable
private fun DataRow(
    row: MatrixRow,
    themes: List<MatrixTheme>,
    peak: Int,
    across: ScrollState,
    onOpenRow: () -> Unit,
    onOpenCell: (MatrixTheme, MatrixCell) -> Unit,
) {
    val linked = row.interviewId != null || row.mediaId != null
    Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min)) {
        Column(
            Modifier
                .width(ROW_HEAD)
                .fillMaxHeight()
                .clip(MaterialTheme.shapes.small)
                .then(if (linked) Modifier.clickable(role = Role.Button, onClickLabel = row.title, onClick = onOpenRow) else Modifier)
                .heightIn(min = 56.dp)
                .padding(end = 8.dp, top = 8.dp, bottom = 8.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Text(
                row.title,
                style = MaterialTheme.typography.bodySmall,
                fontWeight = FontWeight.SemiBold,
                color = if (linked) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            row.date?.let { Text(it, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.field.muted) }
            if (row.artisans.isNotEmpty()) {
                Text(row.artisans.joinToString(", "), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.field.muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        Row(Modifier.weight(1f).horizontalScroll(across)) {
            themes.forEach { theme ->
                key(theme.id) {
                    val cell = row.cells[theme.id]
                    val count = cell?.accepted ?: 0
                    val tint = themeColour(theme.colour) ?: MaterialTheme.colorScheme.primary
                    Box(
                        Modifier
                            .width(CELL)
                            .fillMaxHeight()
                            .heightIn(min = 56.dp)
                            .padding(3.dp)
                            .clip(MaterialTheme.shapes.small)
                            .background(if (count > 0) tint.copy(alpha = 0.10f + 0.45f * count / peak) else MaterialTheme.field.surface50)
                            .then(if (cell != null && count > 0) Modifier.clickable(role = Role.Button, onClickLabel = theme.name) { onOpenCell(theme, cell) } else Modifier),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            if (count > 0) count.toString() else "–",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = if (count > 0) FontWeight.SemiBold else FontWeight.Normal,
                            color = if (count > 0) MaterialTheme.colorScheme.onSurface else MaterialTheme.field.muted,
                            textAlign = TextAlign.Center,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun CellSheet(
    api: ThemesApi,
    codebookId: String,
    target: OpenCell,
    onOpenRecording: (RecordingAt) -> Unit,
    onDismiss: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    var quotes by remember(target) { mutableStateOf(target.cell.quotes) }
    var all by remember(target) { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    ThemeSheet(target.theme.name, onDismiss) {
        Text(target.row.title, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.field.muted)
        quotes.forEach { quote -> key(quote.tagId) { QuoteLine(quote, target.row.title, onOpenRecording) } }
        error?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error) }
        if (!all && target.cell.accepted > quotes.size && target.row.key.isNotBlank()) {
            ShowAllButton(target.cell.accepted, busy) {
                busy = true
                error = null
                scope.launch {
                    attempt { api.matrixCell(codebookId, target.theme.id, target.row.key) }
                        .onSuccess { quotes = it.quotes; all = true }
                        .onFailure { error = it.themesMessage(ThemesText.quotesFailed) }
                    busy = false
                }
            }
        }
    }
}

@Composable
private fun ShowAllButton(count: Int, busy: Boolean, onClick: () -> Unit) {
    TextButton(onClick = onClick, enabled = !busy) { Text(ThemesText.showAll(count)) }
}

@Composable
private fun QuoteLine(quote: MatrixQuote, title: String, onOpenRecording: (RecordingAt) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Quote(quote.quote)
        val media = quote.mediaId
        val at = quote.startMs
        if (media != null) {
            TextButton(onClick = { onOpenRecording(RecordingAt(media, title, quote.mediaType, at)) }) {
                Text(if (at != null) ThemesText.openAt(at) else ThemesText.openRecording)
            }
        }
    }
}

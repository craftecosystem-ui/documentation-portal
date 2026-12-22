package com.fieldrepository.app.themes.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.fieldrepository.app.data.attempt
import com.fieldrepository.app.themes.data.CodebookCreateBody
import com.fieldrepository.app.themes.data.CodebookDetail
import com.fieldrepository.app.themes.data.CodebookList
import com.fieldrepository.app.themes.data.CodebookOut
import com.fieldrepository.app.themes.data.ThemeOption
import com.fieldrepository.app.themes.data.ThemeScopeKind
import com.fieldrepository.app.themes.data.ThemesClient
import com.fieldrepository.app.themes.data.ThemesText
import com.fieldrepository.app.themes.data.themesMessage
import com.fieldrepository.app.ui.ActionRow
import com.fieldrepository.app.ui.AppToggle
import com.fieldrepository.app.ui.Text
import com.fieldrepository.app.ui.field
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private const val REPOSITORY = "REPOSITORY"
private const val QUESTIONNAIRE = "QUESTIONNAIRE"

@Composable
fun ThemesScreen(onOpen: (codebookId: String) -> Unit) {
    val context = LocalContext.current
    val api = remember { ThemesClient.of(context) }
    var query by rememberSaveable { mutableStateOf("") }
    var showArchived by rememberSaveable { mutableStateOf(false) }
    var listing by remember { mutableStateOf<CodebookList?>(null) }
    var failed by remember { mutableStateOf<String?>(null) }
    var reload by remember { mutableIntStateOf(0) }
    var creating by rememberSaveable { mutableStateOf(false) }
    var loadingMore by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()

    LaunchedEffect(query, showArchived, reload) {
        if (query.isNotBlank()) delay(300)
        failed = null
        attempt { api.codebooks(archived = showArchived, q = query.trim().ifBlank { null }) }
            .onSuccess { listing = it }
            .onFailure { failed = it.themesMessage(ThemesText.loadFailed) }
    }

    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        ScreenHeading(ThemesText.title, ThemesText.blurb)
        OutlinedTextField(
            value = query,
            onValueChange = { query = it.take(120) },
            placeholder = { Text(ThemesText.searchCodebooks) },
            leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )
        AppToggle(label = ThemesText.showArchived, checked = showArchived, onCheckedChange = { showArchived = it })
        ActionRow { Button(onClick = { creating = true }) { Text(ThemesText.newCodebook) } }

        val shown = listing
        val error = failed
        when {
            error != null && shown == null -> FailedBlock(error) { reload++ }
            shown == null -> Loading()
            shown.items.isEmpty() && query.isNotBlank() -> EmptyBlock(ThemesText.noMatch, null)
            shown.items.isEmpty() -> EmptyBlock(ThemesText.noCodebooks, ThemesText.noCodebooksHint)
            else -> {
                shown.items.forEach { book -> key(book.id) { CodebookRow(book) { onOpen(book.id) } } }
                error?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error) }
                shown.nextCursor?.let { cursor ->
                    ActionRow {
                        OutlinedButton(
                            enabled = !loadingMore,
                            onClick = {
                                loadingMore = true
                                failed = null
                                scope.launch {
                                    attempt { api.codebooks(archived = showArchived, q = query.trim().ifBlank { null }, cursor = cursor) }
                                        .onSuccess { page -> listing = page.copy(items = shown.items + page.items) }
                                        .onFailure { failed = it.themesMessage(ThemesText.loadFailed) }
                                    loadingMore = false
                                }
                            },
                        ) { Text(ThemesText.showMore) }
                    }
                }
            }
        }
    }

    if (creating) {
        NewCodebookSheet(
            scopes = listing?.scopes.orEmpty(),
            search = { kind, q -> api.options(kind, q.ifBlank { null }).items },
            create = { body -> api.createCodebook(body) },
            onDismiss = { creating = false },
            onCreated = { made -> creating = false; reload++; onOpen(made.id) },
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun CodebookRow(book: CodebookOut, onOpen: () -> Unit) {
    ThemeCard(onClick = onOpen, clickLabel = book.title) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(book.title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
            if (book.archived) Pill(ThemesText.archived)
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(book.scopeLabel, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.field.muted)
            Text("·", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.field.muted)
            Text(ThemesText.themeCount(book.themeCount), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.field.muted)
        }
        book.description?.takeIf { it.isNotBlank() }?.let {
            Text(it, style = MaterialTheme.typography.bodySmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun NewCodebookSheet(
    scopes: List<ThemeScopeKind>,
    search: suspend (kind: String, q: String) -> List<ThemeOption>,
    create: suspend (CodebookCreateBody) -> CodebookDetail,
    onDismiss: () -> Unit,
    onCreated: (CodebookDetail) -> Unit,
) {
    val scope = rememberCoroutineScope()
    val kinds = scopes.ifEmpty { listOf(ThemeScopeKind(REPOSITORY, ThemesText.wholeRepository)) }
    var title by rememberSaveable { mutableStateOf("") }
    var description by rememberSaveable { mutableStateOf("") }
    var kind by rememberSaveable { mutableStateOf(kinds.first().kind) }
    var target by remember { mutableStateOf<ThemeOption?>(null) }
    var seed by remember { mutableStateOf<ThemeOption?>(null) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val needsTarget = kind != REPOSITORY
    val ready = title.isNotBlank() && (!needsTarget || target != null)

    ThemeSheet(ThemesText.newCodebook, onDismiss) {
        OutlinedTextField(
            value = title,
            onValueChange = { title = it.take(120) },
            label = { Text(ThemesText.fieldTitle) },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(ThemesText.fieldCovers, style = MaterialTheme.typography.labelLarge)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                kinds.forEach { option ->
                    FilterChip(
                        selected = kind == option.kind,
                        onClick = { if (kind != option.kind) { kind = option.kind; target = null } },
                        label = { Text(option.label) },
                    )
                }
            }
        }
        if (needsTarget) {
            val label = kinds.firstOrNull { it.kind == kind }?.label ?: kind
            key(kind) {
                OptionSearch(
                    label = label,
                    chosen = target,
                    onChoose = { target = it },
                    search = { q -> search(kind, q) },
                )
            }
        }
        OptionSearch(
            label = ThemesText.seedFromQuestionnaire,
            chosen = seed,
            onChoose = { seed = it },
            search = { q -> search(QUESTIONNAIRE, q) },
            hint = ThemesText.seedHint,
        )
        OutlinedTextField(
            value = description,
            onValueChange = { description = it.take(1_000) },
            label = { Text(ThemesText.fieldDescription) },
            minLines = 2,
            modifier = Modifier.fillMaxWidth(),
        )
        error?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error) }
        ActionRow {
            Button(
                onClick = {
                    busy = true
                    error = null
                    scope.launch {
                        val body = CodebookCreateBody(
                            title = title.trim(),
                            description = description.trim().ifBlank { null },
                            scope = kind,
                            scopeId = if (needsTarget) target?.id else null,
                            seedQuestionnaireId = seed?.id,
                        )
                        attempt { create(body) }
                            .onSuccess { onCreated(it) }
                            .onFailure { error = it.themesMessage(ThemesText.createFailed) }
                        busy = false
                    }
                },
                enabled = ready && !busy,
            ) { Text(ThemesText.createCodebook) }
        }
    }
}

package com.fieldrepository.app.transcript.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.fieldrepository.app.data.attempt
import com.fieldrepository.app.themes.data.CodebookOut
import com.fieldrepository.app.themes.data.PassageTagBody
import com.fieldrepository.app.themes.data.TagOut
import com.fieldrepository.app.themes.data.ThemeOut
import com.fieldrepository.app.themes.data.ThemesApi
import com.fieldrepository.app.themes.data.themesMessage
import com.fieldrepository.app.themes.ui.ColourDot
import com.fieldrepository.app.transcript.data.TranscriptTagText
import com.fieldrepository.app.ui.FieldCircularProgressIndicator
import com.fieldrepository.app.ui.field
import kotlinx.coroutines.launch

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun PassageTagSheet(
    api: ThemesApi,
    mediaId: String,
    books: List<CodebookOut>,
    turnIds: List<String>,
    range: String?,
    onDismiss: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    var bookId by remember { mutableStateOf(books.firstOrNull()?.id) }
    var themes by remember { mutableStateOf<List<ThemeOut>?>(null) }
    var themesFailed by remember { mutableStateOf<String?>(null) }
    var themesLoad by remember { mutableIntStateOf(0) }
    var themeId by remember { mutableStateOf<String?>(null) }
    var note by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var done by remember { mutableStateOf(false) }
    var here by remember { mutableStateOf<List<TagOut>?>(null) }
    var hereNext by remember { mutableStateOf<String?>(null) }
    var hereMore by remember { mutableStateOf(false) }
    var hereError by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(bookId, themesLoad) {
        val id = bookId ?: return@LaunchedEffect
        themes = null
        themeId = null
        themesFailed = null
        attempt { api.codebook(id).themes }
            .onSuccess { loaded -> themes = loaded.filter { !it.retired }.let(::passageThemeOrder) }
            .onFailure { failure ->
                themesFailed = failure.themesMessage(TranscriptTagText.themesFailed)
                themes = emptyList()
            }
    }
    LaunchedEffect(mediaId) {
        attempt { api.tags(mediaId = mediaId) }
            .onSuccess { page -> here = page.items; hereNext = page.nextCursor }
            .onFailure { here = emptyList(); hereError = it.themesMessage(TranscriptTagText.loadFailed) }
    }

    TranscriptSheet(TranscriptTagText.tagPassage, onDismiss) {
        range?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.field.muted) }
        if (books.size > 1) {
            Text(TranscriptTagText.codebook, style = MaterialTheme.typography.labelLarge)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                books.forEach { book ->
                    FilterChip(selected = bookId == book.id, onClick = { bookId = book.id }, label = { Text(book.title) })
                }
            }
        }
        Text(TranscriptTagText.theme, style = MaterialTheme.typography.labelLarge)
        val choices = themes
        val themesError = themesFailed
        when {
            choices == null -> Box(Modifier.fillMaxWidth().padding(8.dp), contentAlignment = Alignment.Center) {
                FieldCircularProgressIndicator(Modifier.size(24.dp))
            }
            themesError != null -> Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    themesError,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                    modifier = Modifier.weight(1f).semantics { liveRegion = LiveRegionMode.Polite },
                )
                TextButton(onClick = { themesLoad++ }) { Text(TranscriptTagText.tryAgain) }
            }
            choices.isEmpty() -> Text(TranscriptTagText.noThemes, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.field.muted)
            else -> FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                choices.forEach { theme ->
                    key(theme.id) {
                        FilterChip(
                            selected = themeId == theme.id,
                            onClick = { themeId = if (themeId == theme.id) null else theme.id },
                            label = { Text(theme.name) },
                            leadingIcon = { ColourDot(theme.colour, 10.dp) },
                        )
                    }
                }
            }
        }
        OutlinedTextField(
            value = note,
            onValueChange = { note = it.take(1_000) },
            label = { Text(TranscriptTagText.note) },
            minLines = 2,
            modifier = Modifier.fillMaxWidth(),
        )
        error?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error) }
        Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
            Button(
                onClick = {
                    val chosen = themeId ?: return@Button
                    val first = turnIds.firstOrNull() ?: return@Button
                    val last = turnIds.lastOrNull() ?: return@Button
                    busy = true
                    error = null
                    done = false
                    scope.launch {
                        attempt {
                            api.tagPassage(PassageTagBody(themeId = chosen, mediaId = mediaId, startTurnId = first, endTurnId = last, note = note.trim().ifBlank { null }))
                        }
                            .onSuccess {
                                done = true
                                note = ""
                                attempt { api.tags(mediaId = mediaId) }
                                    .onSuccess { page -> here = page.items; hereNext = page.nextCursor; hereError = null }
                            }
                            .onFailure { error = it.themesMessage(TranscriptTagText.tagFailed) }
                        busy = false
                    }
                },
                enabled = themeId != null && turnIds.isNotEmpty() && !busy,
            ) {
                if (busy) FieldCircularProgressIndicator(Modifier.size(18.dp)) else Text(TranscriptTagText.tag)
            }
        }
        if (done) {
            Text(
                TranscriptTagText.tagged,
                style = MaterialTheme.typography.bodyMedium,
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth().semantics { liveRegion = LiveRegionMode.Polite },
            )
        }
        HorizontalDivider()
        Text(TranscriptTagText.taggedHere, style = MaterialTheme.typography.labelLarge)
        val tags = here
        when {
            tags == null -> Box(Modifier.fillMaxWidth().padding(8.dp), contentAlignment = Alignment.Center) {
                FieldCircularProgressIndicator(Modifier.size(24.dp))
            }
            tags.isEmpty() -> Text(hereError ?: TranscriptTagText.nothingTagged, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.field.muted)
            else -> Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                tags.forEach { tag ->
                    key(tag.id) {
                        TaggedHereRow(tag) {
                            scope.launch {
                                attempt { api.deleteTag(tag.id).also { if (!it.isSuccessful) throw retrofit2.HttpException(it) } }
                                    .onSuccess { here = here?.filterNot { it.id == tag.id } }
                                    .onFailure { hereError = it.themesMessage(TranscriptTagText.removeFailed) }
                            }
                        }
                    }
                }
                hereError?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error) }
                hereNext?.let { cursor ->
                    Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                        OutlinedButton(
                            onClick = {
                                hereMore = true
                                scope.launch {
                                    attempt { api.tags(mediaId = mediaId, cursor = cursor) }
                                        .onSuccess { page ->
                                            val seen = here.orEmpty().map { it.id }.toSet()
                                            here = here.orEmpty() + page.items.filterNot { it.id in seen }
                                            hereNext = page.nextCursor
                                        }
                                        .onFailure { hereError = it.themesMessage(TranscriptTagText.loadFailed) }
                                    hereMore = false
                                }
                            },
                            enabled = !hereMore,
                        ) { Text(TranscriptTagText.showMore) }
                    }
                }
            }
        }
    }
}

private fun passageThemeOrder(themes: List<ThemeOut>): List<ThemeOut> {
    val ids = themes.map { it.id }.toSet()
    val tops = themes.filter { it.parentId == null || it.parentId !in ids }
    val children = themes.filter { it.parentId != null && it.parentId in ids }.groupBy { it.parentId }
    return tops.flatMap { listOf(it) + children[it.id].orEmpty() }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun TaggedHereRow(tag: TagOut, onRemove: () -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            ColourDot(tag.theme.colour, 10.dp)
            Text(tag.theme.name, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium, modifier = Modifier.weight(1f))
            if (tag.canDelete) TextButton(onClick = onRemove) { Text(TranscriptTagText.remove) }
        }
        tag.quote?.takeIf { it.isNotBlank() }?.let {
            Text("“${it.trim()}”", style = MaterialTheme.typography.bodySmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
        if (tag.status == "SUGGESTED" || tag.transcriptChanged) {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (tag.status == "SUGGESTED") Text(TranscriptTagText.suggested, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
                if (tag.transcriptChanged) Text(TranscriptTagText.transcriptChanged, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.error)
            }
        }
    }
}

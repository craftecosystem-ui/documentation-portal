package com.fieldrepository.app.themes.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.fieldrepository.app.data.attempt
import com.fieldrepository.app.themes.data.SuggestionCreateBody
import com.fieldrepository.app.themes.data.SuggestionRun
import com.fieldrepository.app.themes.data.ThemeRecording
import com.fieldrepository.app.themes.data.ThemesApi
import com.fieldrepository.app.themes.data.ThemesText
import com.fieldrepository.app.themes.data.themesMessage
import com.fieldrepository.app.ui.ActionRow
import com.fieldrepository.app.ui.FieldCheckbox
import com.fieldrepository.app.ui.FieldCircularProgressIndicator
import com.fieldrepository.app.ui.Text
import com.fieldrepository.app.ui.field
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.util.UUID

@Composable
internal fun SuggestSheet(
    api: ThemesApi,
    codebookId: String,
    onDismiss: () -> Unit,
    onStarted: (SuggestionRun) -> Unit,
) {
    val scope = rememberCoroutineScope()
    val clientKey = rememberSaveable(codebookId) { "android-" + UUID.randomUUID().toString() }
    var query by rememberSaveable { mutableStateOf("") }
    var items by remember { mutableStateOf<List<ThemeRecording>?>(null) }
    var next by remember { mutableStateOf<String?>(null) }
    var more by remember { mutableStateOf(false) }
    val picked = remember { mutableStateListOf<String>() }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(query) {
        if (query.isNotBlank()) delay(300)
        attempt { api.recordings(codebookId, q = query.trim().ifBlank { null }) }
            .onSuccess { page -> items = page.items; next = page.nextCursor; error = null }
            .onFailure { items = emptyList(); next = null; error = it.themesMessage(ThemesText.suggestFailed) }
    }

    ThemeSheet(ThemesText.suggestTags, onDismiss) {
        Text(ThemesText.suggestBlurb, style = MaterialTheme.typography.bodyMedium)
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(ThemesText.recordings, style = MaterialTheme.typography.labelLarge)
            Text(ThemesText.suggestLimit, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.field.muted)
        }
        OutlinedTextField(
            value = query,
            onValueChange = { query = it.take(120) },
            placeholder = { Text(ThemesText.searchRecordings) },
            leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )
        val shown = items
        when {
            shown == null -> Loading()
            shown.isEmpty() -> Text(ThemesText.noRecordings, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.field.muted)
            else -> Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                shown.forEach { recording ->
                    key(recording.mediaId) {
                        val on = recording.mediaId in picked
                        val full = picked.size >= ThemesText.maxRecordings
                        RecordingChoice(recording, checked = on, enabled = on || !full) { checked ->
                            if (checked) { if (!full && recording.mediaId !in picked) picked.add(recording.mediaId) } else picked.remove(recording.mediaId)
                        }
                    }
                }
                next?.let { cursor ->
                    ShowMore(more) {
                        more = true
                        scope.launch {
                            attempt { api.recordings(codebookId, q = query.trim().ifBlank { null }, cursor = cursor) }
                                .onSuccess { page ->
                                    val seen = items.orEmpty().map { it.mediaId }.toSet()
                                    items = items.orEmpty() + page.items.filterNot { it.mediaId in seen }
                                    next = page.nextCursor
                                }
                                .onFailure { error = it.themesMessage(ThemesText.suggestFailed) }
                            more = false
                        }
                    }
                }
            }
        }
        Text(ThemesText.picked(picked.size), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.field.muted)
        error?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error) }
        ActionRow {
            Button(
                onClick = {
                    busy = true
                    error = null
                    scope.launch {
                        attempt { api.suggest(codebookId, SuggestionCreateBody(mediaIds = picked.toList(), clientKey = clientKey)) }
                            .onSuccess { onStarted(it) }
                            .onFailure { error = it.themesMessage(ThemesText.suggestFailed) }
                        busy = false
                    }
                },
                enabled = picked.isNotEmpty() && !busy,
            ) {
                if (busy) FieldCircularProgressIndicator(Modifier.size(18.dp)) else Text(ThemesText.suggestTags)
            }
        }
    }
}

@Composable
private fun RecordingChoice(recording: ThemeRecording, checked: Boolean, enabled: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .clip(MaterialTheme.shapes.small)
            .toggleable(value = checked, enabled = enabled, role = Role.Checkbox, onValueChange = onChange)
            .heightIn(min = 48.dp)
            .padding(horizontal = 4.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        FieldCheckbox(checked = checked, onCheckedChange = null, enabled = enabled)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(recording.title, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium, maxLines = 2)
            val meta = listOfNotNull(
                recording.recordedAt?.take(10),
                recording.artisans.takeIf { it.isNotEmpty() }?.joinToString(", "),
                ThemesText.themeCounts(recording.counts.accepted, recording.counts.suggested).takeIf { recording.counts.accepted + recording.counts.suggested > 0 },
            )
            if (meta.isNotEmpty()) Text(meta.joinToString(" · "), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.field.muted)
        }
    }
}

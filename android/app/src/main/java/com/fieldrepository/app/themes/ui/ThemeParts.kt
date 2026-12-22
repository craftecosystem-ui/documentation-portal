package com.fieldrepository.app.themes.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SheetValue
import androidx.compose.material3.rememberBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import com.fieldrepository.app.explorer.data.ExplorerEntry
import com.fieldrepository.app.explorer.ui.ExplorerMediaDialog
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.fieldrepository.app.data.attempt
import com.fieldrepository.app.themes.data.ThemeOption
import com.fieldrepository.app.themes.data.ThemesText
import com.fieldrepository.app.ui.ActionRow
import com.fieldrepository.app.ui.FieldCircularProgressIndicator
import com.fieldrepository.app.ui.Text
import com.fieldrepository.app.ui.field
import kotlinx.coroutines.delay

internal fun themeColour(hex: String?): Color? {
    val raw = hex?.trim()?.removePrefix("#") ?: return null
    if (raw.length != 6) return null
    val value = raw.toLongOrNull(16) ?: return null
    return Color(0xFF000000 or value)
}

@Composable
internal fun ColourDot(hex: String?, size: Dp = 12.dp) {
    val colour = themeColour(hex) ?: MaterialTheme.field.muted
    Box(Modifier.size(size).clip(CircleShape).background(colour))
}

@Composable
internal fun ScreenHeading(title: String, blurb: String?) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(title, display = true, color = MaterialTheme.colorScheme.onSurface, style = MaterialTheme.typography.headlineSmall)
        if (!blurb.isNullOrBlank()) {
            Text(blurb, color = MaterialTheme.field.muted, style = MaterialTheme.typography.bodySmall)
        }
    }
}

@Composable
internal fun ThemeCard(
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null,
    clickLabel: String? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    val shape = MaterialTheme.shapes.medium
    ElevatedCard(
        colors = CardDefaults.elevatedCardColors(containerColor = MaterialTheme.colorScheme.surface),
        shape = shape,
        modifier = modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .then(
                    if (onClick != null) Modifier.clip(shape).clickable(onClickLabel = clickLabel, role = Role.Button, onClick = onClick)
                    else Modifier
                )
                .heightIn(min = 48.dp)
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
            content = content,
        )
    }
}

@Composable
internal fun Pill(text: String, tone: Color = MaterialTheme.field.muted) {
    Text(
        text,
        style = MaterialTheme.typography.labelSmall,
        color = tone,
        modifier = Modifier
            .border(1.dp, tone.copy(alpha = 0.4f), RoundedCornerShape(50))
            .padding(horizontal = 8.dp, vertical = 2.dp),
    )
}

@Composable
internal fun Quote(text: String, maxLines: Int = Int.MAX_VALUE) {
    Row(Modifier.fillMaxWidth()) {
        Box(
            Modifier
                .padding(end = 10.dp)
                .size(width = 3.dp, height = 20.dp)
                .background(MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(2.dp))
        )
        Text(
            "“${text.trim()}”",
            style = MaterialTheme.typography.bodyMedium,
            maxLines = maxLines,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
    }
}

@Composable
internal fun EmptyBlock(title: String, hint: String?) {
    Column(
        Modifier.fillMaxWidth().padding(vertical = 24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Text(title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
        if (!hint.isNullOrBlank()) Text(hint, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.field.muted)
    }
}

internal data class RecordingAt(val mediaId: String, val title: String, val mediaType: String?, val startMs: Long?)

@Composable
internal fun RecordingPlayer(target: RecordingAt, onDismiss: () -> Unit) {
    val entry = remember(target) {
        ExplorerEntry(
            name = target.title.ifBlank { target.mediaId },
            path = target.mediaId,
            mediaId = target.mediaId,
            mediaType = target.mediaType?.takeIf { it.isNotBlank() } ?: "AUDIO",
            transcriptAvailable = true,
        )
    }
    ExplorerMediaDialog(
        entries = listOf(entry),
        start = 0,
        startSeconds = (target.startMs ?: 0L).coerceAtLeast(0L) / 1000.0,
        onSave = null,
        onDismiss = onDismiss,
        positioned = false,
    )
}

@Composable
internal fun FailedBlock(message: String, action: String = ThemesText.tryAgain, onRetry: () -> Unit) {
    Column(
        Modifier.fillMaxWidth().padding(vertical = 24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(message, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.field.muted)
        ActionRow { OutlinedButton(onClick = onRetry) { Text(action) } }
    }
}

@Composable
internal fun Loading() {
    Box(Modifier.fillMaxWidth().padding(24.dp), contentAlignment = Alignment.Center) {
        FieldCircularProgressIndicator(Modifier.size(28.dp))
    }
}

@Composable
internal fun ShowMore(loading: Boolean, onClick: () -> Unit) {
    ActionRow {
        OutlinedButton(onClick = onClick, enabled = !loading) {
            if (loading) FieldCircularProgressIndicator(Modifier.size(18.dp)) else Text(ThemesText.showMore)
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ThemeSheet(title: String, onDismiss: () -> Unit, content: @Composable ColumnScope.() -> Unit) {
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberBottomSheetState(initialValue = SheetValue.Hidden, enabledValues = setOf(SheetValue.Hidden, SheetValue.Expanded)),
    ) {
        Column(
            Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp).padding(bottom = 20.dp).navigationBarsPadding(),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            content()
        }
    }
}

@Composable
internal fun SheetActions(confirm: String, busy: Boolean, enabled: Boolean, onCancel: () -> Unit, onConfirm: () -> Unit) {
    ActionRow {
        OutlinedButton(onClick = onCancel) { Text(ThemesText.cancel) }
        Button(onClick = onConfirm, enabled = enabled && !busy) {
            if (busy) FieldCircularProgressIndicator(Modifier.size(18.dp)) else Text(confirm)
        }
    }
}

@Composable
internal fun OptionSearch(
    label: String,
    chosen: ThemeOption?,
    onChoose: (ThemeOption?) -> Unit,
    search: suspend (String) -> List<ThemeOption>,
    hint: String? = null,
) {
    var query by remember { mutableStateOf("") }
    var results by remember { mutableStateOf<List<ThemeOption>?>(null) }
    LaunchedEffect(query, chosen) {
        if (chosen != null) return@LaunchedEffect
        if (query.isNotBlank()) delay(300)
        results = attempt { search(query.trim()) }.getOrDefault(emptyList())
    }
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(label, style = MaterialTheme.typography.labelLarge)
        if (!hint.isNullOrBlank()) Text(hint, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.field.muted)
        if (chosen != null) {
            ThemeCard(onClick = { onChoose(null) }, clickLabel = ThemesText.change) {
                Text(chosen.label, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
                chosen.sub?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.field.muted) }
            }
        } else {
            OutlinedTextField(
                value = query,
                onValueChange = { query = it.take(120) },
                placeholder = { Text(ThemesText.searchToChoose) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
            val shown = results
            when {
                shown == null -> Loading()
                shown.isEmpty() -> Text(ThemesText.noOptions, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.field.muted)
                else -> Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    shown.forEach { option ->
                        Column(
                            Modifier
                                .fillMaxWidth()
                                .clip(MaterialTheme.shapes.small)
                                .clickable(role = Role.Button) { onChoose(option) }
                                .heightIn(min = 48.dp)
                                .padding(horizontal = 12.dp, vertical = 8.dp),
                            verticalArrangement = Arrangement.Center,
                        ) {
                            Text(option.label, style = MaterialTheme.typography.bodyMedium)
                            option.sub?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.field.muted) }
                        }
                    }
                }
            }
        }
    }
}

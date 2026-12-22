package com.fieldrepository.app.themes.ui

import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.fieldrepository.app.data.attempt
import com.fieldrepository.app.themes.data.CodebookDetail
import com.fieldrepository.app.themes.data.CodebookPatchBody
import com.fieldrepository.app.themes.data.ThemeCreateBody
import com.fieldrepository.app.themes.data.ThemeOut
import com.fieldrepository.app.themes.data.ThemesApi
import com.fieldrepository.app.themes.data.ThemesText
import com.fieldrepository.app.themes.data.themesRefusal
import com.fieldrepository.app.ui.AppToggle
import com.fieldrepository.app.ui.Text
import kotlinx.coroutines.launch
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

private const val STALE_VERSION = "STALE_VERSION"

@Composable
internal fun CodebookEditorSheet(
    api: ThemesApi,
    book: CodebookDetail,
    onDismiss: () -> Unit,
    onSaved: (CodebookDetail) -> Unit,
    onStale: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    var title by rememberSaveable(book.id) { mutableStateOf(book.title) }
    var description by rememberSaveable(book.id) { mutableStateOf(book.description.orEmpty()) }
    var archived by rememberSaveable(book.id) { mutableStateOf(book.archived) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var stale by remember { mutableStateOf(false) }

    ThemeSheet(ThemesText.editCodebook, onDismiss) {
        OutlinedTextField(
            value = title,
            onValueChange = { title = it.take(120) },
            label = { Text(ThemesText.fieldTitle) },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )
        OutlinedTextField(
            value = description,
            onValueChange = { description = it.take(1_000) },
            label = { Text(ThemesText.fieldDescription) },
            minLines = 2,
            modifier = Modifier.fillMaxWidth(),
        )
        AppToggle(
            label = ThemesText.archivedToggle,
            checked = archived,
            onCheckedChange = { archived = it },
            description = ThemesText.archivedHint,
        )
        error?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error) }
        SheetActions(
            confirm = if (stale) ThemesText.tryAgain else ThemesText.save,
            busy = busy,
            enabled = title.isNotBlank(),
            onCancel = onDismiss,
            onConfirm = {
                if (stale) {
                    onStale()
                    return@SheetActions
                }
                busy = true
                error = null
                scope.launch {
                    val body = CodebookPatchBody(
                        title = title.trim().takeIf { it != book.title },
                        description = description.trim().takeIf { it != book.description.orEmpty() },
                        archived = archived.takeIf { it != book.archived },
                        version = book.version,
                    )
                    attempt { api.updateCodebook(book.id, body) }
                        .onSuccess { onSaved(it) }
                        .onFailure { failure ->
                            val refusal = failure.themesRefusal(ThemesText.saveFailed)
                            error = refusal.message
                            stale = refusal.code == STALE_VERSION
                        }
                    busy = false
                }
            },
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ThemeEditorSheet(
    api: ThemesApi,
    codebookId: String,
    theme: ThemeOut?,
    themes: List<ThemeOut>,
    palette: List<String>,
    onDismiss: () -> Unit,
    onSaved: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    val key = theme?.id ?: "new"
    var name by rememberSaveable(key) { mutableStateOf(theme?.name.orEmpty()) }
    var description by rememberSaveable(key) { mutableStateOf(theme?.description.orEmpty()) }
    var colour by rememberSaveable(key) { mutableStateOf(theme?.colour ?: palette.getOrElse(themes.size % palette.size.coerceAtLeast(1)) { "" }) }
    var parentId by rememberSaveable(key) { mutableStateOf(theme?.parentId) }
    var retired by rememberSaveable(key) { mutableStateOf(theme?.retired ?: false) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val hasChildren = theme != null && themes.any { it.parentId == theme.id }
    val parents = if (hasChildren) emptyList() else themes.filter { it.parentId == null && !it.retired && it.id != theme?.id }
    val swatches = (palette + listOfNotNull(theme?.colour)).filter { themeColour(it) != null }.distinctBy { it.uppercase() }

    ThemeSheet(if (theme == null) ThemesText.addTheme else ThemesText.editTheme, onDismiss) {
        OutlinedTextField(
            value = name,
            onValueChange = { name = it.take(80) },
            label = { Text(ThemesText.fieldName) },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )
        OutlinedTextField(
            value = description,
            onValueChange = { description = it.take(1_000) },
            label = { Text(ThemesText.fieldDescription) },
            minLines = 2,
            modifier = Modifier.fillMaxWidth(),
        )
        if (swatches.isNotEmpty()) {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(ThemesText.fieldColour, style = MaterialTheme.typography.labelLarge)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    swatches.forEach { hex -> Swatch(hex, selected = hex.equals(colour, ignoreCase = true)) { colour = hex } }
                }
            }
        }
        if (parents.isNotEmpty()) {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(ThemesText.subThemeOf, style = MaterialTheme.typography.labelLarge)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(selected = parentId == null, onClick = { parentId = null }, label = { Text(ThemesText.none) })
                    parents.forEach { parent ->
                        FilterChip(
                            selected = parentId == parent.id,
                            onClick = { parentId = parent.id },
                            label = { Text(parent.name) },
                            leadingIcon = { ColourDot(parent.colour, 10.dp) },
                        )
                    }
                }
            }
        }
        if (theme != null) {
            AppToggle(
                label = ThemesText.retiredToggle,
                checked = retired,
                onCheckedChange = { retired = it },
                description = ThemesText.retiredHint,
            )
        }
        error?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error) }
        SheetActions(
            confirm = if (theme == null) ThemesText.addTheme else ThemesText.save,
            busy = busy,
            enabled = name.isNotBlank(),
            onCancel = onDismiss,
            onConfirm = {
                busy = true
                error = null
                scope.launch {
                    val cleanName = name.trim()
                    val cleanDescription = description.trim()
                    attempt {
                        if (theme == null) {
                            api.createTheme(
                                codebookId,
                                ThemeCreateBody(
                                    name = cleanName,
                                    description = cleanDescription.ifBlank { null },
                                    colour = colour.takeIf { themeColour(it) != null },
                                    parentId = parentId,
                                ),
                            )
                        } else {
                            val patch = buildJsonObject {
                                if (cleanName != theme.name) put("name", cleanName)
                                if (cleanDescription != theme.description.orEmpty()) put("description", cleanDescription.ifBlank { null })
                                if (!colour.equals(theme.colour, ignoreCase = true) && themeColour(colour) != null) put("colour", colour)
                                if (parentId != theme.parentId) put("parentId", parentId)
                                if (retired != theme.retired) put("retired", retired)
                            }
                            if (patch.isNotEmpty()) api.updateTheme(theme.id, patch) else theme
                        }
                    }
                        .onSuccess { onSaved() }
                        .onFailure { error = it.themesRefusal(ThemesText.saveFailed).message }
                    busy = false
                }
            },
        )
    }
}

@Composable
private fun Swatch(hex: String, selected: Boolean, onPick: () -> Unit) {
    Box(
        Modifier
            .size(48.dp)
            .clip(CircleShape)
            .clickable(role = Role.RadioButton, onClick = onPick)
            .semantics { this.selected = selected; contentDescription = hex },
        contentAlignment = Alignment.Center,
    ) {
        Box(
            Modifier
                .size(36.dp)
                .then(if (selected) Modifier.border(2.dp, MaterialTheme.colorScheme.onSurface, CircleShape) else Modifier),
            contentAlignment = Alignment.Center,
        ) {
            ColourDot(hex, if (selected) 26.dp else 32.dp)
        }
    }
}

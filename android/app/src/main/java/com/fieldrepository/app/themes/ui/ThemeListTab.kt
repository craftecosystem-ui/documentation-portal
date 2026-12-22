package com.fieldrepository.app.themes.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.fieldrepository.app.themes.data.ThemeOut
import com.fieldrepository.app.themes.data.ThemesText
import com.fieldrepository.app.ui.ActionRow
import com.fieldrepository.app.ui.Text
import com.fieldrepository.app.ui.field

internal object ThemeTree {
    fun ordered(themes: List<ThemeOut>): List<Pair<ThemeOut, Int>> {
        val ids = themes.map { it.id }.toSet()
        val tops = themes.filter { it.parentId == null || it.parentId !in ids }.sortedWith(compareBy({ it.sortOrder }, { it.name.lowercase() }))
        val children = themes.filter { it.parentId != null && it.parentId in ids }.groupBy { it.parentId }
        return tops.flatMap { top ->
            listOf(top to 0) + children[top.id].orEmpty().sortedWith(compareBy({ it.sortOrder }, { it.name.lowercase() })).map { it to 1 }
        }
    }
}

@Composable
internal fun ThemeListTab(
    themes: List<ThemeOut>,
    canEdit: Boolean,
    onAdd: () -> Unit,
    onEdit: (ThemeOut) -> Unit,
) {
    var retiredOpen by rememberSaveable { mutableStateOf(false) }
    val active = ThemeTree.ordered(themes.filter { !it.retired })
    val retired = themes.filter { it.retired }.sortedBy { it.name.lowercase() }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (canEdit) ActionRow { Button(onClick = onAdd) { Text(ThemesText.addTheme) } }
        if (active.isEmpty() && retired.isEmpty()) {
            EmptyBlock(ThemesText.noThemes, if (canEdit) ThemesText.noThemesHint else null)
        }
        active.forEach { (theme, depth) -> key(theme.id) { ThemeRow(theme, depth, canEdit, onEdit) } }
        if (retired.isNotEmpty()) {
            HorizontalDivider(Modifier.padding(vertical = 4.dp))
            Row(
                Modifier
                    .fillMaxWidth()
                    .clip(MaterialTheme.shapes.small)
                    .clickable(role = Role.Button) { retiredOpen = !retiredOpen }
                    .heightIn(min = 48.dp)
                    .padding(horizontal = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(ThemesText.retiredSection(retired.size), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.field.muted, modifier = Modifier.weight(1f))
                Icon(if (retiredOpen) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore, contentDescription = null, tint = MaterialTheme.field.muted)
            }
            if (retiredOpen) retired.forEach { theme -> key(theme.id) { ThemeRow(theme, 0, canEdit, onEdit) } }
        }
    }
}

@Composable
private fun ThemeRow(theme: ThemeOut, depth: Int, canEdit: Boolean, onEdit: (ThemeOut) -> Unit) {
    ThemeCard(
        modifier = Modifier.padding(start = (depth * 20).dp),
        onClick = if (canEdit) ({ onEdit(theme) }) else null,
        clickLabel = ThemesText.editTheme,
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            ColourDot(theme.colour)
            Text(
                theme.name,
                style = MaterialTheme.typography.bodyLarge,
                fontWeight = if (depth == 0) FontWeight.SemiBold else FontWeight.Medium,
                color = if (theme.retired) MaterialTheme.field.muted else MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.weight(1f),
            )
        }
        Text(
            ThemesText.themeCounts(theme.counts.accepted, theme.counts.suggested),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.field.muted,
            modifier = Modifier.padding(start = 22.dp),
        )
        theme.description?.takeIf { it.isNotBlank() }?.let {
            Text(it, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(start = 22.dp), maxLines = 3)
        }
    }
}

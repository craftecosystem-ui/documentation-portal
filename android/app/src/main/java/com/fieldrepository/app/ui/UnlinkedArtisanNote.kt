package com.fieldrepository.app.ui

import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics

data class LeftArtisan(val ids: List<String>, val names: List<String>, val place: String)

internal fun leftArtisanSentence(names: List<String>): String {
    val named = names.filter { it.isNotBlank() }
    val list = if (named.size < 2) named.firstOrNull() ?: "the artisan" else named.dropLast(1).joinToString(", ") + " and " + named.last()
    return "No longer linked to $list."
}

@Composable
fun UnlinkedArtisanNote(left: LeftArtisan?, onLinkAgain: (LeftArtisan) -> Unit) {
    if (left == null) return
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(
            leftArtisanSentence(left.names),
            Modifier.weight(1f).semantics { liveRegion = LiveRegionMode.Polite },
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            style = MaterialTheme.typography.bodySmall,
        )
        TextButton(onClick = { onLinkAgain(left) }) { Text("Link again") }
    }
}

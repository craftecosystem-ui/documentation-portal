package com.fieldrepository.app.archive.ui

import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.FormatQuote
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.fieldrepository.app.archive.data.ArchiveRepository
import com.fieldrepository.app.archive.data.ArchiveScope
import com.fieldrepository.app.ui.Text

val LocalAskArchiveOpen = compositionLocalOf<(String) -> Unit> { {} }

@Composable
fun AskArchiveButton(
    scopeKind: String,
    scopeId: String,
    label: String,
    modifier: Modifier = Modifier,
) {
    val open = LocalAskArchiveOpen.current
    val context = LocalContext.current
    val available by produceState(initialValue = false, context) {
        value = ArchiveRepository.get(context).available()
    }
    if (!available) return
    var showing by rememberSaveable(scopeKind, scopeId) { mutableStateOf(false) }
    OutlinedButton(
        onClick = { showing = true },
        modifier = modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("ask.open"),
    ) {
        Icon(Icons.Filled.FormatQuote, contentDescription = null, modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(8.dp))
        Text(ArchiveCopy.TITLE)
    }
    if (showing) {
        AskArchiveSheet(
            scope = ArchiveScope(kind = scopeKind, id = scopeId),
            label = label,
            onOpen = { answerId ->
                showing = false
                open(answerId)
            },
            onDismiss = { showing = false },
        )
    }
}

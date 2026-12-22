package com.fieldrepository.app.archive.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.fieldrepository.app.archive.data.ArchiveRepository
import com.fieldrepository.app.archive.data.ArchiveScope
import com.fieldrepository.app.archive.data.ArchiveScopeKind

@Composable
fun AskScreen(
    onOpen: (String) -> Unit,
    onError: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val repository = remember(context) { ArchiveRepository.get(context) }
    val feed = remember(repository) { ArchiveFeed(repository, scopeKind = null, scopeId = null) }
    LaunchedEffect(feed) { feed.load() }
    Column(
        modifier = modifier.fillMaxWidth().testTag("ask.screen"),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        AskQuestionForm(
            repository = repository,
            scope = remember { ArchiveScope(kind = ArchiveScopeKind.ALL) },
            onAsked = { answer -> onOpen(answer.id) },
            onError = onError,
        )
        ArchiveFeedList(feed = feed, onOpen = onOpen)
    }
}

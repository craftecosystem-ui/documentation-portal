package com.fieldrepository.app.archive.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.fieldrepository.app.archive.data.ArchiveRepository
import com.fieldrepository.app.archive.data.ArchiveScope
import com.fieldrepository.app.archive.data.ArchiveScopeKind
import com.fieldrepository.app.ui.Text
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AskArchiveSheet(
    scope: ArchiveScope,
    label: String,
    onOpen: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    val repository = remember(context) { ArchiveRepository.get(context) }
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val listed = scope.kind in ArchiveScopeKind.ONE_RECORD && !scope.id.isNullOrBlank()
    val feed = remember(repository, scope.kind, scope.id) { ArchiveFeed(repository, scope.kind, scope.id) }
    var failure by remember(scope) { mutableStateOf<String?>(null) }
    var notice by remember(scope) { mutableStateOf<String?>(null) }
    val coroutines = rememberCoroutineScope()
    LaunchedEffect(feed, listed) { if (listed) feed.load() }
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surface,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .imePadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp)
                .testTag("ask.sheet"),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                if (label.isBlank()) ArchiveCopy.TITLE else ArchiveCopy.askAbout(label),
                display = true,
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.semantics { heading() },
            )
            AskQuestionForm(
                repository = repository,
                scope = scope,
                onAsked = { answer -> onOpen(answer.id) },
                onStillWorking = {
                    failure = null
                    notice = ArchiveCopy.STILL_WORKING
                    if (listed) coroutines.launch { feed.load() }
                },
                onError = {
                    notice = null
                    failure = it
                },
            )
            failure?.let {
                Text(it, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error)
            }
            notice?.let { ArchiveNotice(it) }
            if (listed) ArchiveFeedList(feed = feed, onOpen = onOpen)
            Spacer(Modifier.height(24.dp))
        }
    }
}

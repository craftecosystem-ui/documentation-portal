package com.fieldrepository.app.archive.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.fieldrepository.app.analytics.ScreenAction
import com.fieldrepository.app.analytics.trackAction
import com.fieldrepository.app.archive.data.ArchiveAnswer
import com.fieldrepository.app.archive.data.ArchiveLimits
import com.fieldrepository.app.archive.data.ArchiveRepository
import com.fieldrepository.app.archive.data.ArchiveScope
import com.fieldrepository.app.archive.data.ArchiveStillWorking
import com.fieldrepository.app.archive.data.ArchiveText
import com.fieldrepository.app.archive.data.archiveFailure
import com.fieldrepository.app.data.attempt
import com.fieldrepository.app.ui.ActionRow
import com.fieldrepository.app.ui.FieldCircularProgressIndicator
import com.fieldrepository.app.ui.Text
import com.fieldrepository.app.ui.field
import kotlinx.coroutines.launch

@Composable
internal fun AskQuestionForm(
    repository: ArchiveRepository,
    scope: ArchiveScope?,
    onAsked: (ArchiveAnswer) -> Unit,
    onStillWorking: () -> Unit,
    onError: (String) -> Unit,
    modifier: Modifier = Modifier,
    draftKey: String = "${scope?.kind}:${scope?.id}",
) {
    var question by rememberSaveable(draftKey) { mutableStateOf("") }
    var asking by remember { mutableStateOf(false) }
    val coroutines = rememberCoroutineScope()
    val ready = scope != null && !asking && question.trim().length >= ArchiveLimits.QUESTION_MIN
    val submit: () -> Unit = {
        if (ready && scope != null) {
            coroutines.launch {
                asking = true
                attempt { repository.ask(question, scope) }
                    .onSuccess { answer ->
                        trackAction(ScreenAction.SUBMIT)
                        question = ""
                        onAsked(answer)
                    }
                    .onFailure { failure ->
                        if (failure is ArchiveStillWorking) {
                            trackAction(ScreenAction.SUBMIT)
                            question = ""
                            onStillWorking()
                        } else {
                            onError(archiveFailure(failure, ArchiveCopy.ASK_FAILED, ArchiveCopy.OFFLINE))
                        }
                    }
                asking = false
            }
        }
    }
    Column(modifier = modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedTextField(
            value = question,
            onValueChange = { question = it.take(ArchiveLimits.QUESTION_MAX) },
            label = { Text(ArchiveCopy.FIELD) },
            enabled = !asking,
            minLines = 2,
            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences, imeAction = ImeAction.Send),
            keyboardActions = KeyboardActions(onSend = { submit() }),
            modifier = Modifier.fillMaxWidth().testTag("ask.question"),
        )
        ActionRow {
            Button(
                onClick = submit,
                enabled = ready,
                modifier = Modifier.heightIn(min = 48.dp).testTag("ask.submit"),
            ) {
                if (asking) {
                    FieldCircularProgressIndicator(
                        modifier = Modifier.size(18.dp),
                        color = MaterialTheme.colorScheme.onPrimary,
                    )
                } else {
                    Text(ArchiveCopy.ASK)
                }
            }
        }
    }
}

@Composable
internal fun ArchiveWaitLine(text: String?, modifier: Modifier = Modifier) {
    Row(
        modifier = modifier.fillMaxWidth().heightIn(min = 48.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        FieldCircularProgressIndicator(modifier = Modifier.size(18.dp))
        text?.let { Text(it, color = MaterialTheme.field.muted, style = MaterialTheme.typography.bodyMedium) }
    }
}

@Composable
internal fun ArchiveNotice(text: String, modifier: Modifier = Modifier) {
    Text(
        text,
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.field.muted,
        modifier = modifier
            .fillMaxWidth()
            .semantics { liveRegion = LiveRegionMode.Polite }
            .testTag("ask.notice"),
    )
}

@Composable
internal fun ArchiveAnswerRow(answer: ArchiveAnswer, onOpen: () -> Unit, modifier: Modifier = Modifier) {
    val preview = when {
        answer.pending -> ArchiveCopy.QUEUED
        answer.failed -> ArchiveCopy.FAILED
        answer.notCovered -> ArchiveCopy.NOT_COVERED
        else -> answer.answer.orEmpty()
    }
    val meta = ArchiveText.meta(answer)
    Surface(
        onClick = onOpen,
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("ask.row"),
    ) {
        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(
                answer.question,
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 3,
                overflow = TextOverflow.Ellipsis,
            )
            if (meta.isNotEmpty()) {
                Text(meta, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.field.muted)
            }
            if (preview.isNotBlank()) {
                Text(
                    preview,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Composable
internal fun ArchiveFeedList(feed: ArchiveFeed, onOpen: (String) -> Unit, modifier: Modifier = Modifier) {
    val coroutines = rememberCoroutineScope()
    Column(modifier = modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (feed.cached) {
            Text(ArchiveCopy.SAVED_COPY, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.field.muted)
        }
        when {
            feed.loading && feed.items.isEmpty() -> ArchiveWaitLine(null)
            feed.items.isEmpty() && feed.error == null -> Text(
                ArchiveCopy.EMPTY,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.field.muted,
            )
        }
        feed.items.forEach { answer ->
            key(answer.id) {
                ArchiveAnswerRow(answer = answer, onOpen = { onOpen(answer.id) })
            }
        }
        feed.error?.let {
            Text(it, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error)
        }
        if (feed.hasMore) {
            ActionRow {
                OutlinedButton(
                    onClick = { coroutines.launch { feed.more() } },
                    enabled = !feed.loadingMore,
                    modifier = Modifier.heightIn(min = 48.dp).testTag("ask.more"),
                ) {
                    Text(ArchiveCopy.SHOW_MORE)
                }
            }
        }
    }
}

package com.fieldrepository.app.themes.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.fieldrepository.app.analytics.ScreenAction
import com.fieldrepository.app.analytics.trackAction
import com.fieldrepository.app.data.attempt
import com.fieldrepository.app.themes.data.TagDecisionBody
import com.fieldrepository.app.themes.data.TagOut
import com.fieldrepository.app.themes.data.ThemesApi
import com.fieldrepository.app.themes.data.ThemesText
import com.fieldrepository.app.themes.data.themesMessage
import com.fieldrepository.app.ui.ActionRow
import com.fieldrepository.app.ui.Text
import com.fieldrepository.app.ui.field
import kotlinx.coroutines.launch

private const val SUGGESTED = "SUGGESTED"

@Composable
internal fun ThemeReviewTab(
    api: ThemesApi,
    codebookId: String,
    refreshKey: Int,
    onOpenRecording: (RecordingAt) -> Unit,
    onDecided: () -> Unit,
    onError: (String) -> Unit,
) {
    val scope = rememberCoroutineScope()
    var items by remember(codebookId) { mutableStateOf<List<TagOut>?>(null) }
    var next by remember(codebookId) { mutableStateOf<String?>(null) }
    var failed by remember(codebookId) { mutableStateOf<String?>(null) }
    var more by remember { mutableStateOf(false) }
    var deciding by remember { mutableStateOf<String?>(null) }
    var attemptKey by remember { mutableIntStateOf(0) }

    LaunchedEffect(codebookId, refreshKey, attemptKey) {
        failed = null
        attempt { api.tags(codebookId = codebookId, status = SUGGESTED) }
            .onSuccess { page -> items = page.items; next = page.nextCursor }
            .onFailure { failed = it.themesMessage(ThemesText.reviewFailed) }
    }

    val shown = items
    val error = failed
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        when {
            error != null && shown == null -> FailedBlock(error) { attemptKey++ }
            shown == null -> Loading()
            shown.isEmpty() -> EmptyBlock(ThemesText.nothingToReview, ThemesText.nothingToReviewHint)
            else -> {
                shown.forEach { tag ->
                    key(tag.id) {
                        SuggestionCard(
                            tag = tag,
                            busy = deciding == tag.id,
                            onOpenRecording = onOpenRecording,
                            onDecide = { decision ->
                                deciding = tag.id
                                scope.launch {
                                    attempt { api.decide(tag.id, TagDecisionBody(decision)) }
                                        .onSuccess {
                                            trackAction(if (decision == "ACCEPT") ScreenAction.APPROVE else ScreenAction.REJECT)
                                            items = items?.filterNot { it.id == tag.id }
                                            if (items.isNullOrEmpty() && next != null) attemptKey++
                                            onDecided()
                                        }
                                        .onFailure { onError(it.themesMessage(ThemesText.decideFailed)) }
                                    deciding = null
                                }
                            },
                        )
                    }
                }
                next?.let { cursor ->
                    ShowMore(more) {
                        more = true
                        scope.launch {
                            attempt { api.tags(codebookId = codebookId, status = SUGGESTED, cursor = cursor) }
                                .onSuccess { page ->
                                    val seen = items.orEmpty().map { it.id }.toSet()
                                    items = items.orEmpty() + page.items.filterNot { it.id in seen }
                                    next = page.nextCursor
                                }
                                .onFailure { onError(it.themesMessage(ThemesText.reviewFailed)) }
                            more = false
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SuggestionCard(tag: TagOut, busy: Boolean, onOpenRecording: (RecordingAt) -> Unit, onDecide: (String) -> Unit) {
    ThemeCard {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            ColourDot(tag.theme.colour)
            Text(tag.theme.name, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
        }
        TagBody(tag)
        TagSource(tag, onOpenRecording)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            tag.confidence?.let { Pill(ThemesText.confidence(it)) }
            if (tag.transcriptChanged) Pill(ThemesText.transcriptChanged, MaterialTheme.colorScheme.error)
            if (tag.answerChanged) Pill(ThemesText.answerChanged, MaterialTheme.colorScheme.error)
        }
        tag.rationale?.takeIf { it.isNotBlank() }?.let {
            Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.field.muted)
        }
        ActionRow {
            OutlinedButton(onClick = { onDecide("REJECT") }, enabled = !busy) { Text(ThemesText.reject) }
            Button(onClick = { onDecide("ACCEPT") }, enabled = !busy) { Text(ThemesText.accept) }
        }
    }
}

@Composable
internal fun TagBody(tag: TagOut) {
    val quote = tag.quote?.takeIf { it.isNotBlank() } ?: tag.answer?.text?.takeIf { it.isNotBlank() }
    quote?.let { Quote(it, maxLines = 8) }
    tag.note?.takeIf { it.isNotBlank() }?.let {
        Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.field.muted)
    }
}

@Composable
internal fun TagSource(tag: TagOut, onOpenRecording: (RecordingAt) -> Unit) {
    val recording = tag.recording
    val answer = tag.answer
    when {
        recording != null -> Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(recording.title, style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.Medium)
            val meta = listOfNotNull(recording.recordedAt?.take(10), recording.artisans.takeIf { it.isNotEmpty() }?.joinToString(", "))
            if (meta.isNotEmpty()) Text(meta.joinToString(" · "), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.field.muted)
            val at = tag.startMs
            TextButton(onClick = { onOpenRecording(RecordingAt(recording.mediaId, recording.title, recording.mediaType, at)) }) {
                Text(if (at != null) ThemesText.openAt(at) else ThemesText.openRecording)
            }
        }
        answer != null -> Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(listOfNotNull(answer.questionCode, answer.question.takeIf { it.isNotBlank() }).joinToString(" "), style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.Medium)
            val meta = listOfNotNull(answer.interviewTitle.takeIf { it.isNotBlank() }, answer.interviewDate, answer.who)
            if (meta.isNotEmpty()) Text(meta.joinToString(" · "), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.field.muted)
        }
    }
}

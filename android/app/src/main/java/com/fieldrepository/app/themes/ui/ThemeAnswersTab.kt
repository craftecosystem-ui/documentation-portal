package com.fieldrepository.app.themes.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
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
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.fieldrepository.app.data.attempt
import com.fieldrepository.app.themes.data.AnswerTagBody
import com.fieldrepository.app.themes.data.TagOut
import com.fieldrepository.app.themes.data.ThemeAnswer
import com.fieldrepository.app.themes.data.ThemeOut
import com.fieldrepository.app.themes.data.ThemesApi
import com.fieldrepository.app.themes.data.ThemesText
import com.fieldrepository.app.themes.data.themesMessage
import com.fieldrepository.app.ui.ActionRow
import com.fieldrepository.app.ui.Text
import com.fieldrepository.app.ui.field
import kotlinx.coroutines.launch

@Composable
internal fun ThemeAnswersTab(
    api: ThemesApi,
    codebookId: String,
    themes: List<ThemeOut>,
    canTag: Boolean,
    onChanged: () -> Unit,
    onMessage: (String) -> Unit,
    onError: (String) -> Unit,
) {
    val scope = rememberCoroutineScope()
    var items by remember(codebookId) { mutableStateOf<List<ThemeAnswer>?>(null) }
    var next by remember(codebookId) { mutableStateOf<String?>(null) }
    var failed by remember(codebookId) { mutableStateOf<String?>(null) }
    var more by remember { mutableStateOf(false) }
    var attemptKey by remember { mutableIntStateOf(0) }

    LaunchedEffect(codebookId, attemptKey) {
        failed = null
        attempt { api.answers(codebookId) }
            .onSuccess { page -> items = page.items; next = page.nextCursor }
            .onFailure { failed = it.themesMessage(ThemesText.answersFailed) }
    }

    fun replace(answerId: String, change: (ThemeAnswer) -> ThemeAnswer) {
        items = items?.map { if (it.answerId == answerId) change(it) else it }
    }

    val shown = items
    val error = failed
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        when {
            error != null && shown == null -> FailedBlock(error) { attemptKey++ }
            shown == null -> Loading()
            shown.isEmpty() -> EmptyBlock(ThemesText.noAnswers, null)
            else -> {
                shown.forEach { answer ->
                    key(answer.answerId) {
                        AnswerCard(
                            answer = answer,
                            themes = themes,
                            canTag = canTag,
                            onTag = { theme ->
                                attempt { api.tagAnswer(AnswerTagBody(themeId = theme.id, answerId = answer.answerId)) }
                                    .onSuccess { made ->
                                        replace(answer.answerId) { it.copy(tags = it.tags + made) }
                                        onMessage(ThemesText.tagged)
                                        onChanged()
                                    }
                                    .onFailure { onError(it.themesMessage(ThemesText.tagFailed)) }
                                    .isSuccess
                            },
                            onRemove = { tag ->
                                scope.launch {
                                    attempt { api.deleteTag(tag.id).also { if (!it.isSuccessful) throw retrofit2.HttpException(it) } }
                                        .onSuccess {
                                            replace(answer.answerId) { a -> a.copy(tags = a.tags.filterNot { it.id == tag.id }) }
                                            onMessage(ThemesText.removed)
                                            onChanged()
                                        }
                                        .onFailure { onError(it.themesMessage(ThemesText.removeFailed)) }
                                }
                            },
                        )
                    }
                }
                next?.let { cursor ->
                    ShowMore(more) {
                        more = true
                        scope.launch {
                            attempt { api.answers(codebookId, cursor = cursor) }
                                .onSuccess { page ->
                                    val seen = items.orEmpty().map { it.answerId }.toSet()
                                    items = items.orEmpty() + page.items.filterNot { it.answerId in seen }
                                    next = page.nextCursor
                                }
                                .onFailure { onError(it.themesMessage(ThemesText.answersFailed)) }
                            more = false
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun AnswerCard(
    answer: ThemeAnswer,
    themes: List<ThemeOut>,
    canTag: Boolean,
    onTag: suspend (ThemeOut) -> Boolean,
    onRemove: (TagOut) -> Unit,
) {
    val scope = rememberCoroutineScope()
    var chosen by remember(answer.answerId) { mutableStateOf<ThemeOut?>(null) }
    var menu by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    ThemeCard {
        val question = listOfNotNull(answer.questionCode, answer.question.takeIf { it.isNotBlank() }).joinToString(" ")
        if (question.isNotBlank()) Text(question, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
        Text(answer.text, style = MaterialTheme.typography.bodyMedium, maxLines = 10, overflow = TextOverflow.Ellipsis)
        val meta = listOfNotNull(answer.interviewTitle.takeIf { it.isNotBlank() }, answer.interviewDate, answer.who)
        if (meta.isNotEmpty()) Text(meta.joinToString(" · "), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.field.muted)
        if (answer.tags.isNotEmpty()) {
            HorizontalDivider()
            answer.tags.forEach { tag -> key(tag.id) { TagLine(tag, onRemove) } }
        }
        if (canTag && themes.isNotEmpty()) {
            ActionRow {
                Box {
                    OutlinedButton(onClick = { menu = true }) {
                        chosen?.let { ColourDot(it.colour, 10.dp); Spacer(Modifier.width(8.dp)) }
                        Text(chosen?.name ?: ThemesText.chooseTheme, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                        ThemeTree.ordered(themes).forEach { (theme, depth) ->
                            DropdownMenuItem(
                                text = { Text(if (depth > 0) "   ${theme.name}" else theme.name) },
                                leadingIcon = { ColourDot(theme.colour, 10.dp) },
                                onClick = { chosen = theme; menu = false },
                            )
                        }
                    }
                }
                Button(
                    onClick = {
                        val theme = chosen ?: return@Button
                        busy = true
                        scope.launch {
                            if (onTag(theme)) chosen = null
                            busy = false
                        }
                    },
                    enabled = chosen != null && !busy,
                ) { Text(ThemesText.tag) }
            }
        }
    }
}

@Composable
internal fun TagLine(tag: TagOut, onRemove: ((TagOut) -> Unit)?) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        ColourDot(tag.theme.colour, 10.dp)
        Text(tag.theme.name, style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.Medium, modifier = Modifier.weight(1f, fill = false))
        if (tag.status == "SUGGESTED") Pill(ThemesText.suggested)
        if (tag.answerChanged) Pill(ThemesText.answerChanged, MaterialTheme.colorScheme.error)
        if (tag.transcriptChanged) Pill(ThemesText.transcriptChanged, MaterialTheme.colorScheme.error)
        Spacer(Modifier.weight(1f))
        if (onRemove != null && tag.canDelete) TextButton(onClick = { onRemove(tag) }) { Text(ThemesText.remove) }
    }
}

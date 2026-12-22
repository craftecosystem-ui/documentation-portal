package com.fieldrepository.app.archive.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.fieldrepository.app.archive.data.ArchiveLimits
import com.fieldrepository.app.archive.data.ArchiveText
import com.fieldrepository.app.data.attempt
import com.fieldrepository.app.questionnaire.data.QSession
import com.fieldrepository.app.questionnaire.data.QuestionnaireFilters
import com.fieldrepository.app.questionnaire.data.QuestionnaireV2
import com.fieldrepository.app.ui.ActionRow
import com.fieldrepository.app.ui.SelectOption
import com.fieldrepository.app.ui.ServerMultiSelectField
import com.fieldrepository.app.ui.Text
import com.fieldrepository.app.ui.field
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

@Composable
internal fun InterviewChooser(
    chosen: List<SelectOption>,
    onChange: (List<SelectOption>) -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val questionnaire = remember(context) { QuestionnaireV2.get(context) }
    var term by remember { mutableStateOf("") }
    var found by remember { mutableStateOf<List<SelectOption>>(emptyList()) }
    var seen by remember { mutableStateOf<List<SelectOption>>(emptyList()) }
    var loading by remember { mutableStateOf(true) }
    var failed by remember { mutableStateOf(false) }
    var reload by remember { mutableIntStateOf(0) }
    LaunchedEffect(questionnaire, term, reload) {
        val search = term.trim()
        loading = true
        failed = false
        if (search.isNotEmpty()) delay(ArchiveLimits.SEARCH_DELAY_MS)
        attempt {
            withContext(Dispatchers.IO) {
                questionnaire.sessionsPage(QuestionnaireFilters().withQ(search), limit = ArchiveLimits.INTERVIEW_PAGE)
            }
        }
            .onSuccess { page ->
                found = page.items.map { interviewOption(it) }
                seen = (seen + found).distinctBy { it.value }
                failed = page.offline && page.items.isEmpty()
            }
            .onFailure {
                found = emptyList()
                failed = true
            }
        loading = false
    }
    val known = (chosen + seen).distinctBy { it.value }
    val rows = chosen.filter { pick -> found.none { it.value == pick.value } } + found
    Column(
        modifier = modifier.fillMaxWidth().testTag("ask.interviews"),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        if (known.isNotEmpty() || !failed) {
            ServerMultiSelectField(
                label = ArchiveCopy.PICK_INTERVIEWS,
                known = known,
                rows = rows,
                selected = chosen.map { it.value }.toSet(),
                loading = loading,
                onQuery = { term = it },
                emptyMessage = ArchiveCopy.NO_INTERVIEWS,
            ) { ids ->
                val pool = known.associateBy { it.value }
                val kept = chosen.filter { it.value in ids }
                val added = ids.filter { id -> kept.none { it.value == id } }.mapNotNull { pool[it] }
                onChange((kept + added).take(ArchiveLimits.MAX_IDS))
            }
        }
        if (failed) {
            Text(
                ArchiveCopy.INTERVIEWS_FAILED,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.error,
            )
            ActionRow {
                OutlinedButton(
                    onClick = { reload++ },
                    enabled = !loading,
                    modifier = Modifier.heightIn(min = 48.dp).testTag("ask.interviews.retry"),
                ) { Text(ArchiveCopy.TRY_AGAIN) }
            }
        }
        if (chosen.size >= ArchiveLimits.MAX_IDS) {
            Text(
                ArchiveCopy.interviewCap(ArchiveLimits.MAX_IDS),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.field.muted,
            )
        }
    }
}

internal fun interviewOption(session: QSession): SelectOption {
    val title = listOf(session.title, session.questionnaire?.title, session.legacyTitle)
        .firstOrNull { !it.isNullOrBlank() }
        ?.trim()
    val workshop = listOf(session.workshop?.name, session.workshop?.title)
        .firstOrNull { !it.isNullOrBlank() }
        ?.trim()
    val day = ArchiveText.day(session.sessionDate?.take(10)) ?: ArchiveText.day(session.startedAt)
    val label = listOfNotNull(title, workshop, day).joinToString(" · ")
    val people = (session.participants.map { it.name } + session.respondents.map { it.name })
        .map { it.trim() }
        .filter { it.isNotEmpty() }
        .distinct()
        .joinToString(", ")
    val hint = listOf(people, session.place?.trim().orEmpty())
        .filter { it.isNotEmpty() }
        .joinToString(" · ")
        .takeIf { it.isNotEmpty() }
    return SelectOption(session.id, label.ifEmpty { ArchiveCopy.INTERVIEW }, hint)
}

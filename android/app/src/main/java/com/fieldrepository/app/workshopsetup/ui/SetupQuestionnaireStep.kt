package com.fieldrepository.app.workshopsetup.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.fieldrepository.app.ui.ActionRow
import com.fieldrepository.app.ui.AppToggle
import com.fieldrepository.app.ui.SearchableSelectField
import com.fieldrepository.app.ui.SelectOption
import com.fieldrepository.app.ui.Text
import com.fieldrepository.app.workshopsetup.data.QuestionnaireMode
import com.fieldrepository.app.workshopsetup.data.SetupQuestionDraft
import com.fieldrepository.app.workshopsetup.data.SetupSectionDraft
import com.fieldrepository.app.workshopsetup.data.SetupSourceQuestionnaireDto
import com.fieldrepository.app.workshopsetup.data.WorkshopSetupDraft
import com.fieldrepository.app.workshopsetup.data.WorkshopSetupRules

private fun questionnaireLabel(form: SetupSourceQuestionnaireDto): String = listOfNotNull(
    form.title?.trim().orEmpty(),
    if (form.sections == 1) "1 section" else "${form.sections} sections",
    if (form.isShared) "Shared" else null,
).joinToString(" · ")

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun SetupQuestionnaireStep(
    draft: WorkshopSetupDraft,
    questionnaires: List<SetupSourceQuestionnaireDto>?,
    shown: Int,
    total: Int,
    search: String,
    searchFailed: Boolean,
    onSearch: (String) -> Unit,
    onChange: (WorkshopSetupDraft) -> Unit,
) {
    val modes = QuestionnaireMode.entries
    SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
        modes.forEachIndexed { index, mode ->
            SegmentedButton(
                selected = draft.questionnaireMode == mode,
                onClick = { onChange(draft.copy(questionnaireMode = mode)) },
                shape = SegmentedButtonDefaults.itemShape(index = index, count = modes.size),
                modifier = Modifier.heightIn(min = 48.dp),
            ) { Text(mode.label) }
        }
    }
    when (draft.questionnaireMode) {
        QuestionnaireMode.COPY -> {
            val options = remember(questionnaires) { questionnaires.orEmpty().map { SelectOption(it.id, questionnaireLabel(it)) } }
            val source = questionnaires?.firstOrNull { it.id == draft.cloneFromId }
            SearchableSelectField(
                label = "Questionnaire to copy *",
                options = options,
                selectedValue = draft.cloneFromId,
                placeholder = if (questionnaires == null) "Loading…" else "Choose a questionnaire",
                includeNone = false,
                enabled = questionnaires != null,
                searchable = true,
                onSelect = { onChange(draft.copy(cloneFromId = it)) },
            )
            if (questionnaires != null && total > shown) {
                SourceSearchField(
                    label = "Find questionnaires",
                    value = search,
                    capLine = "Showing $shown of $total. Search to find others.",
                    failed = searchFailed,
                    onValueChange = onSearch,
                )
            }
            OutlinedTextField(
                value = draft.cloneTitle,
                onValueChange = { onChange(draft.copy(cloneTitle = it.take(WorkshopSetupRules.QUESTIONNAIRE_TITLE_MAX))) },
                label = { Text("Title of the copy") },
                placeholder = { Text(source?.title?.let { "$it (copy)" } ?: "Same as the original") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
        }
        QuestionnaireMode.BUILD -> {
            OutlinedTextField(
                value = draft.buildTitle,
                onValueChange = { onChange(draft.copy(buildTitle = it.take(WorkshopSetupRules.QUESTIONNAIRE_TITLE_MAX))) },
                label = { Text("Questionnaire title *") },
                placeholder = { Text("Field visit questions") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
            SectionsBuilder(sections = draft.sections, onChange = { onChange(draft.copy(sections = it)) })
        }
        QuestionnaireMode.NONE -> Text(
            "No questionnaire for this visit.",
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            style = MaterialTheme.typography.bodyMedium,
        )
    }
}

private fun <T> List<T>.replacedAt(index: Int, item: T): List<T> = mapIndexed { at, old -> if (at == index) item else old }

private fun <T> List<T>.removedAt(index: Int): List<T> = filterIndexed { at, _ -> at != index }

@Composable
private fun SectionsBuilder(sections: List<SetupSectionDraft>, onChange: (List<SetupSectionDraft>) -> Unit) {
    sections.forEachIndexed { sectionIndex, section ->
        val number = sectionIndex + 1
        OutlinedCard(shape = RoundedCornerShape(12.dp), modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    OutlinedTextField(
                        value = section.title,
                        onValueChange = {
                            onChange(sections.replacedAt(sectionIndex, section.copy(title = it.take(WorkshopSetupRules.SECTION_TITLE_MAX))))
                        },
                        label = { Text("Section $number title *") },
                        singleLine = true,
                        modifier = Modifier.weight(1f),
                    )
                    if (sections.size > 1) {
                        IconButton(onClick = { onChange(sections.removedAt(sectionIndex)) }) {
                            Icon(Icons.Filled.Delete, contentDescription = "Remove section $number", modifier = Modifier.size(20.dp))
                        }
                    }
                }
                section.questions.forEachIndexed { questionIndex, question ->
                    QuestionRow(
                        number = "$number.${questionIndex + 1}",
                        question = question,
                        removable = section.questions.size > 1,
                        onChange = { next ->
                            onChange(sections.replacedAt(sectionIndex, section.copy(questions = section.questions.replacedAt(questionIndex, next))))
                        },
                        onRemove = {
                            onChange(sections.replacedAt(sectionIndex, section.copy(questions = section.questions.removedAt(questionIndex))))
                        },
                    )
                }
                ActionRow {
                    OutlinedButton(
                        onClick = {
                            onChange(sections.replacedAt(sectionIndex, section.copy(questions = section.questions + SetupQuestionDraft())))
                        },
                        enabled = section.questions.size < WorkshopSetupRules.QUESTIONS_MAX,
                        modifier = Modifier.heightIn(min = 48.dp),
                    ) {
                        Icon(Icons.Filled.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                        Text("Add question", modifier = Modifier.padding(start = 6.dp))
                    }
                }
            }
        }
    }
    ActionRow {
        OutlinedButton(
            onClick = { onChange(sections + SetupSectionDraft()) },
            enabled = sections.size < WorkshopSetupRules.SECTIONS_MAX,
            modifier = Modifier.heightIn(min = 48.dp),
        ) {
            Icon(Icons.Filled.Add, contentDescription = null, modifier = Modifier.size(18.dp))
            Text("Add section", modifier = Modifier.padding(start = 6.dp))
        }
    }
}

@Composable
private fun QuestionRow(
    number: String,
    question: SetupQuestionDraft,
    removable: Boolean,
    onChange: (SetupQuestionDraft) -> Unit,
    onRemove: () -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp), modifier = Modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(
                value = question.prompt,
                onValueChange = { onChange(question.copy(prompt = it.take(WorkshopSetupRules.QUESTION_MAX))) },
                label = { Text("Question $number *") },
                placeholder = { Text("Ask a question") },
                modifier = Modifier.weight(1f),
            )
            if (removable) {
                IconButton(onClick = onRemove) {
                    Icon(Icons.Filled.Delete, contentDescription = "Remove question $number", modifier = Modifier.size(20.dp))
                }
            }
        }
        AppToggle(
            label = "Required",
            checked = question.isRequired,
            onCheckedChange = { onChange(question.copy(isRequired = it)) },
        )
    }
}

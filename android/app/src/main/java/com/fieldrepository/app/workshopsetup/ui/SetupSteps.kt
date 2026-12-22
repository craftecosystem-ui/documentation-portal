package com.fieldrepository.app.workshopsetup.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.fieldrepository.app.ui.AppToggle
import com.fieldrepository.app.ui.CraftPickerField
import com.fieldrepository.app.ui.FieldDateRangeField
import com.fieldrepository.app.ui.FieldLinearProgressIndicator
import com.fieldrepository.app.ui.Text
import com.fieldrepository.app.workshopsetup.data.SetupCraftDto
import com.fieldrepository.app.workshopsetup.data.SetupStep
import com.fieldrepository.app.workshopsetup.data.WorkshopSetupDraft
import com.fieldrepository.app.workshopsetup.data.WorkshopSetupRules

@Composable
internal fun SetupStepper(steps: List<SetupStep>, current: Int) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
        Text(
            WorkshopSetupCopy.stepLine(current, steps.size, steps[current].label),
            color = MaterialTheme.colorScheme.onSurface,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier.semantics { heading() },
        )
        FieldLinearProgressIndicator(
            progress = { (current + 1).toFloat() / steps.size },
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

@Composable
internal fun SetupVisitStep(draft: WorkshopSetupDraft, showErrors: Boolean, onChange: (WorkshopSetupDraft) -> Unit) {
    OutlinedTextField(
        value = draft.title,
        onValueChange = { onChange(draft.copy(title = it.take(WorkshopSetupRules.TITLE_MAX))) },
        label = { Text("Title *") },
        placeholder = { Text("Pingla field visit") },
        isError = showErrors && draft.title.isBlank(),
        singleLine = true,
        modifier = Modifier.fillMaxWidth(),
    )
    OutlinedTextField(
        value = draft.venue,
        onValueChange = { onChange(draft.copy(venue = it.take(WorkshopSetupRules.VENUE_MAX))) },
        label = { Text("Venue *") },
        placeholder = { Text("Village, hall or centre") },
        isError = showErrors && draft.venue.isBlank(),
        singleLine = true,
        modifier = Modifier.fillMaxWidth(),
    )
    FieldDateRangeField(
        label = "Workshop duration",
        start = WorkshopSetupRules.dayOf(draft.startDate),
        end = WorkshopSetupRules.dayOf(draft.endDate),
        onRangeChange = { start, end ->
            onChange(draft.copy(startDate = start?.toString().orEmpty(), endDate = end?.toString().orEmpty()))
        },
    )
}

@Composable
internal fun SetupCraftsStep(draft: WorkshopSetupDraft, crafts: List<SetupCraftDto>, onChange: (WorkshopSetupDraft) -> Unit) {
    CraftPickerField(
        label = "Crafts",
        selectedIds = draft.craftIds,
        multiple = true,
        placeholder = "Choose the crafts of this visit",
        fallbackNames = crafts.associate { it.id to it.name },
        onChange = { onChange(draft.copy(craftIds = it)) },
    )
}

@Composable
internal fun SetupIntervieweeStep(
    draft: WorkshopSetupDraft,
    crafts: List<SetupCraftDto>,
    showErrors: Boolean,
    onChange: (WorkshopSetupDraft) -> Unit,
) {
    AppToggle(
        label = "Add a placeholder interviewee",
        description = "Fill in their details during the visit.",
        checked = draft.placeholderOn,
        onCheckedChange = { onChange(draft.copy(placeholderOn = it)) },
    )
    if (!draft.placeholderOn) return
    OutlinedTextField(
        value = draft.placeholderName,
        onValueChange = { onChange(draft.copy(placeholderName = it.take(WorkshopSetupRules.PLACEHOLDER_NAME_MAX))) },
        label = { Text("Name *") },
        placeholder = { Text("Interviewee to be confirmed") },
        isError = showErrors && draft.placeholderName.isBlank(),
        singleLine = true,
        modifier = Modifier.fillMaxWidth(),
    )
    CraftPickerField(
        label = "Craft",
        selectedIds = listOfNotNull(draft.placeholderCraftId.ifEmpty { null }),
        placeholder = if (draft.craftIds.isEmpty()) "Choose a craft" else "The visit's first craft",
        fallbackNames = crafts.associate { it.id to it.name },
        allowedIds = draft.craftIds.toSet().ifEmpty { null },
        onChange = { onChange(draft.copy(placeholderCraftId = it.firstOrNull().orEmpty())) },
    )
}

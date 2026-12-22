package com.fieldrepository.app.workshopsetup.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.fieldrepository.app.ui.ActionRow
import com.fieldrepository.app.ui.AppToggle
import com.fieldrepository.app.ui.SearchableMultiSelectField
import com.fieldrepository.app.ui.SelectOption
import com.fieldrepository.app.ui.Text
import com.fieldrepository.app.workshopsetup.data.SetupPersonDto
import com.fieldrepository.app.workshopsetup.data.WorkshopSetupDraft
import com.fieldrepository.app.workshopsetup.data.WorkshopSetupRules

@Composable
internal fun SetupAnnounceStep(
    draft: WorkshopSetupDraft,
    selfId: String?,
    anyone: Boolean,
    directory: List<SetupPersonDto>?,
    preview: PreviewState,
    onPreview: () -> Unit,
    onChange: (WorkshopSetupDraft) -> Unit,
) {
    val options = remember(draft.team, directory, anyone) {
        val team = draft.team.map { SelectOption(it.userId, WorkshopSetupRules.personLabel(it.name, it.email)) }
        val known = team.map { it.value }.toSet()
        if (!anyone) {
            team
        } else {
            team + directory.orEmpty()
                .filter { it.id !in known }
                .map { SelectOption(it.id, WorkshopSetupRules.personLabel(it.name, it.email)) }
        }
    }
    val teamDefault = WorkshopSetupRules.teamRecipients(draft.team, selfId)

    AppToggle(
        label = "Announce the visit",
        description = "An e-mail and a notification to each person.",
        checked = draft.announceOn,
        onCheckedChange = { onChange(draft.copy(announceOn = it)) },
    )
    if (!draft.announceOn) return
    SearchableMultiSelectField(
        label = "Send to *",
        options = options,
        selected = draft.recipients.toSet(),
        placeholder = "Choose people",
        emptyMessage = if (anyone) "Nobody to choose" else "Add people to the team first",
        chipOrder = draft.recipients,
        onSelectedChange = { chosen ->
            val kept = draft.recipients.filter { it in chosen }
            onChange(draft.copy(recipients = kept + chosen.filter { it !in kept }, recipientsTouched = true))
        },
    )
    if (draft.recipientsTouched && teamDefault.isNotEmpty()) {
        TextButton(
            onClick = { onChange(draft.copy(recipients = teamDefault, recipientsTouched = false)) },
            modifier = Modifier.heightIn(min = 48.dp),
        ) { Text("Use the team") }
    }
    OutlinedTextField(
        value = draft.message,
        onValueChange = { onChange(draft.copy(message = it.take(WorkshopSetupRules.MESSAGE_MAX))) },
        label = { Text("Message") },
        placeholder = { Text("Travel plans, what to bring, who to call") },
        supportingText = { Text("${draft.message.length} / ${WorkshopSetupRules.MESSAGE_MAX}") },
        minLines = 4,
        modifier = Modifier.fillMaxWidth(),
    )
    ActionRow {
        OutlinedButton(onClick = onPreview, enabled = !preview.loading, modifier = Modifier.heightIn(min = 48.dp)) {
            Icon(Icons.Outlined.Visibility, contentDescription = null, modifier = Modifier.size(18.dp))
            Text(if (preview.loading) "Preparing…" else "Preview e-mail", modifier = Modifier.padding(start = 6.dp))
        }
    }
    preview.error?.let { SetupError(it) }
    preview.preview?.let { shown ->
        OutlinedCard(
            shape = RoundedCornerShape(12.dp),
            modifier = Modifier.fillMaxWidth().semantics { liveRegion = LiveRegionMode.Polite },
        ) {
            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(shown.subject, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.onSurface)
                Text(shown.text, color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)
            }
        }
    }
}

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
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.PersonAdd
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.OutlinedTextField
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.fieldrepository.app.ui.ActionRow
import com.fieldrepository.app.ui.LoadFailedCard
import com.fieldrepository.app.ui.SearchableMultiSelectField
import com.fieldrepository.app.ui.SearchableSelectField
import com.fieldrepository.app.ui.SelectOption
import com.fieldrepository.app.ui.Text
import com.fieldrepository.app.workshopsetup.data.SetupPersonDto
import com.fieldrepository.app.workshopsetup.data.SetupSourceWorkshopDto
import com.fieldrepository.app.workshopsetup.data.SetupTeamMember
import com.fieldrepository.app.workshopsetup.data.WorkshopSetupDraft
import com.fieldrepository.app.workshopsetup.data.WorkshopSetupRules
import java.time.format.DateTimeFormatter
import java.util.Locale

private const val PICK_SEPARATOR = "\n"

private val SHORT_DATE: DateTimeFormatter = DateTimeFormatter.ofPattern("dd MMM yyyy", Locale.UK)

private fun workshopLabel(workshop: SetupSourceWorkshopDto): String = listOfNotNull(
    workshop.title?.trim().orEmpty(),
    WorkshopSetupRules.dayOf(workshop.startDate.orEmpty())?.format(SHORT_DATE),
    if (workshop.rosterCount == 1) "1 person" else "${workshop.rosterCount} people",
).joinToString(" · ")

private val levelOptions: List<SelectOption> =
    WorkshopSetupRules.ACCESS_LEVELS.map { SelectOption(it, WorkshopSetupRules.levelLabel(it)) }

@Composable
internal fun SourceSearchField(label: String, value: String, capLine: String, failed: Boolean, onValueChange: (String) -> Unit) {
    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        label = { Text(label) },
        placeholder = { Text("Title") },
        supportingText = {
            if (failed) {
                Text("Couldn't search. Type again to retry.", color = MaterialTheme.colorScheme.error)
            } else {
                Text(capLine)
            }
        },
        singleLine = true,
        modifier = Modifier.fillMaxWidth(),
    )
}

@Composable
internal fun SetupTeamStep(
    draft: WorkshopSetupDraft,
    selfId: String?,
    anyone: Boolean,
    workshops: List<SetupSourceWorkshopDto>?,
    workshopsShown: Int,
    workshopsTotal: Int,
    workshopSearch: String,
    workshopSearchFailed: Boolean,
    directory: List<SetupPersonDto>?,
    directoryError: String?,
    directorySearch: String,
    copy: CopyState,
    onCopyFrom: (String) -> Unit,
    onWorkshopSearch: (String) -> Unit,
    onDirectorySearch: (String) -> Unit,
    onDirectoryRetry: () -> Unit,
    onChange: (WorkshopSetupDraft) -> Unit,
) {
    var pickedRaw by rememberSaveable { mutableStateOf("") }
    var pickedLevel by rememberSaveable { mutableStateOf(WorkshopSetupRules.DEFAULT_LEVEL) }
    val picked = pickedRaw.split(PICK_SEPARATOR).filter { it.isNotEmpty() }.toSet()
    val onTeam = remember(draft.team) { draft.team.map { it.userId }.toSet() }
    val workshopOptions = remember(workshops) { workshops.orEmpty().map { SelectOption(it.id, workshopLabel(it)) } }
    val peopleOptions = remember(directory, onTeam, selfId) {
        directory.orEmpty()
            .filter { it.id !in onTeam && it.id != selfId }
            .map { SelectOption(it.id, WorkshopSetupRules.personLabel(it.name, it.email)) }
    }
    val directoryCut = (directory?.size ?: 0) >= WorkshopSetupRules.DIRECTORY_CEILING

    fun setTeam(next: List<SetupTeamMember>, removedCopied: Boolean = false) {
        onChange(WorkshopSetupRules.withTeam(draft.copy(copiedRemoved = draft.copiedRemoved || removedCopied), next, selfId, anyone))
    }

    SearchableSelectField(
        label = "Copy the team of",
        options = workshopOptions,
        selectedValue = draft.copyFromWorkshopId,
        placeholder = if (workshops == null) "Loading…" else "None",
        includeNone = true,
        enabled = workshops != null && !copy.loading,
        searchable = true,
        onSelect = onCopyFrom,
    )
    if (workshops != null && workshopsTotal > workshopsShown) {
        SourceSearchField(
            label = "Find workshops",
            value = workshopSearch,
            capLine = "Showing the latest $workshopsShown of $workshopsTotal. Search to find others.",
            failed = workshopSearchFailed,
            onValueChange = onWorkshopSearch,
        )
    }
    if (copy.loading) Text("Copying the team…", color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
    copy.error?.let { SetupError(it) }

    SearchableMultiSelectField(
        label = "Add people",
        options = peopleOptions,
        selected = picked,
        placeholder = when {
            directory != null -> "Choose people"
            directoryError != null -> "Couldn't load people"
            else -> "Loading…"
        },
        emptyMessage = "Nobody else to add",
        enabled = directory != null,
        onSelectedChange = { pickedRaw = it.joinToString(PICK_SEPARATOR) },
    )
    directoryError?.let { LoadFailedCard(it, onRetry = onDirectoryRetry) }
    if (directoryCut || directorySearch.isNotEmpty()) {
        OutlinedTextField(
            value = directorySearch,
            onValueChange = onDirectorySearch,
            label = { Text("Find people") },
            placeholder = { Text("Name or e-mail") },
            supportingText = if (directoryCut) {
                { Text("Showing the first ${WorkshopSetupRules.DIRECTORY_CEILING}. Search to find others.") }
            } else {
                null
            },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )
    }
    SearchableSelectField(
        label = "Access",
        options = levelOptions,
        selectedValue = pickedLevel,
        includeNone = false,
        searchable = false,
        onSelect = { pickedLevel = it },
    )
    ActionRow {
        Button(
            onClick = {
                val people = directory.orEmpty().filter { it.id in picked && it.id !in onTeam }
                if (people.isNotEmpty()) {
                    setTeam(draft.team + people.map { SetupTeamMember(it.id, it.name, it.email, pickedLevel) })
                    pickedRaw = ""
                }
            },
            enabled = picked.isNotEmpty(),
            modifier = Modifier.heightIn(min = 48.dp),
        ) {
            Icon(Icons.Filled.PersonAdd, contentDescription = null, modifier = Modifier.size(18.dp))
            Text("Add", modifier = Modifier.padding(start = 6.dp))
        }
    }

    if (draft.team.isEmpty()) {
        Text("No team yet. The workshop stays open to everyone.", color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)
        return
    }
    OutlinedCard(shape = RoundedCornerShape(12.dp), modifier = Modifier.fillMaxWidth()) {
        draft.team.forEachIndexed { index, member ->
            if (index > 0) HorizontalDivider()
            TeamMemberRow(
                member = member,
                onLevel = { level -> setTeam(draft.team.map { if (it.userId == member.userId) it.copy(accessLevel = level) else it }) },
                onRemove = { setTeam(draft.team.filter { it.userId != member.userId }, removedCopied = member.copiedLevel != null) },
            )
        }
    }
    if (selfId != null && selfId !in onTeam) {
        Text("You get Edit access too.", color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
    }
}

@Composable
private fun TeamMemberRow(member: SetupTeamMember, onLevel: (String) -> Unit, onRemove: () -> Unit) {
    val name = WorkshopSetupRules.memberName(member.name, member.email)
    Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(modifier = Modifier.weight(1f)) {
                Text(name, fontWeight = FontWeight.Medium, color = MaterialTheme.colorScheme.onSurface)
                if (!member.name.isNullOrBlank() && !member.email.isNullOrBlank()) {
                    Text(member.email, color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
                }
            }
            IconButton(onClick = onRemove) {
                Icon(Icons.Filled.Close, contentDescription = "Remove $name")
            }
        }
        SearchableSelectField(
            label = "Access for $name",
            options = levelOptions,
            selectedValue = member.accessLevel,
            includeNone = false,
            searchable = false,
            onSelect = onLevel,
        )
    }
}

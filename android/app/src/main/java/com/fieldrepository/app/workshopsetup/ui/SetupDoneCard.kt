package com.fieldrepository.app.workshopsetup.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material3.Button
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.fieldrepository.app.ui.ActionRow
import com.fieldrepository.app.ui.Text
import com.fieldrepository.app.workshopsetup.data.SetupResultDto

private fun people(count: Int): String = if (count == 1) "1 person" else "$count people"

internal fun announcementLine(result: SetupResultDto): String {
    if (result.announced == 0 && result.alreadyAnnounced == 0) return "Not sent"
    return listOfNotNull(
        if (result.announced > 0) "Sent to ${people(result.announced)}" else null,
        if (result.alreadyAnnounced > 0) "${result.alreadyAnnounced} already had it" else null,
    ).joinToString(" · ")
}

@Composable
internal fun SetupDoneCard(
    result: SetupResultDto,
    placeholderName: String?,
    onOpenWorkshop: () -> Unit,
    onAnother: () -> Unit,
) {
    SetupOutcomeCard(
        heading = "The field visit is set up",
        rows = doneRows(result, placeholderName),
        onOpenWorkshop = onOpenWorkshop,
        onAnother = onAnother,
    )
}

@Composable
internal fun SetupAlreadyDoneCard(title: String, onOpenWorkshop: () -> Unit, onAnother: () -> Unit) {
    SetupOutcomeCard(
        heading = "This visit is already set up.",
        rows = listOfNotNull(title.trim().ifEmpty { null }?.let { "Workshop" to it }),
        onOpenWorkshop = onOpenWorkshop,
        onAnother = onAnother,
    )
}

private fun doneRows(result: SetupResultDto, placeholderName: String?): List<Pair<String, String>> =
    listOf(
        "Workshop" to result.workshop.title.orEmpty(),
        "Questionnaire" to if (result.questionnaireId != null) "Attached" else "None",
        "Team" to if (result.roster.isEmpty()) "Open to everyone" else people(result.roster.size),
        "Interviewee" to if (result.placeholderArtisanId != null) placeholderName?.ifEmpty { null } ?: "Placeholder added" else "None",
        "Announcement" to announcementLine(result),
    )

@Composable
private fun SetupOutcomeCard(
    heading: String,
    rows: List<Pair<String, String>>,
    onOpenWorkshop: () -> Unit,
    onAnother: () -> Unit,
) {
    ElevatedCard(
        colors = CardDefaults.elevatedCardColors(containerColor = MaterialTheme.colorScheme.surface),
        shape = RoundedCornerShape(16.dp),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(modifier = Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Icon(Icons.Filled.CheckCircle, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                Text(
                    heading,
                    display = true,
                    style = MaterialTheme.typography.titleLarge,
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.semantics { heading() },
                )
            }
            rows.forEach { (label, value) ->
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(label, color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.labelMedium)
                    Text(value, color = MaterialTheme.colorScheme.onSurface, style = MaterialTheme.typography.bodyMedium)
                }
            }
            ActionRow {
                OutlinedButton(onClick = onAnother, modifier = Modifier.heightIn(min = 48.dp)) { Text("Set up another") }
                Button(onClick = onOpenWorkshop, modifier = Modifier.heightIn(min = 48.dp)) { Text("Open the workshop") }
            }
        }
    }
}

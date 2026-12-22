package com.fieldrepository.app.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AdminPanelSettings
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.HourglassTop
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.fieldrepository.app.data.TaskDto

const val TASK_STATUS_REASON_MAX_LENGTH = 1000

typealias TaskReviewAction = (task: TaskDto, next: String, reason: String?, onDone: (String?) -> Unit) -> Unit

@Composable
internal fun TaskReviewControls(
    task: TaskDto,
    assigneeName: String?,
    onReview: TaskReviewAction
) {
    val targets = taskOverrideTargets(task.status)
    if (targets.isEmpty()) return

    var busy by remember(task.id) { mutableStateOf(false) }
    var error by remember(task.id) { mutableStateOf<String?>(null) }
    var confirming by rememberSaveable(task.id) { mutableStateOf<String?>(null) }
    var reason by rememberSaveable(task.id) { mutableStateOf("") }

    confirming?.let { next ->
        val copy = taskOverrideConfirm(task.status, next, assigneeName)
        val returning = next != TASK_STATUS_DONE
        val whom = assigneeName?.takeIf { it.isNotBlank() } ?: "this assignee"
        AlertDialog(
            onDismissRequest = { confirming = null },
            title = { Text(copy.title) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(copy.body)
                    if (copy.note.isNotBlank()) {
                        Text(
                            copy.note,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    if (returning) {
                        OutlinedTextField(
                            value = reason,
                            onValueChange = { reason = it.take(TASK_STATUS_REASON_MAX_LENGTH) },
                            label = { Text("Note for $whom (optional)") },
                            minLines = 2,
                            maxLines = 5,
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    val note = if (returning) reason.trim().takeIf { it.isNotEmpty() } else null
                    confirming = null
                    busy = true
                    error = null
                    onReview(task, next, note) { failure ->
                        busy = false
                        error = failure
                        if (failure == null) reason = ""
                    }
                }) { Text(copy.confirmLabel) }
            },
            dismissButton = { TextButton(onClick = { confirming = null }) { Text("Cancel") } }
        )
    }

    HorizontalDivider(color = MaterialTheme.field.hairline)
    if (taskAwaitingReview(task)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Icon(
                Icons.Filled.HourglassTop,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(16.dp)
            )
            Text(
                "Handed in" + (formatTaskDate(task.completedAt).takeIf { it != "-" }?.let { " on $it" } ?: "") +
                    " and waiting on a decision.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurface
            )
        }
    }
    error?.let { ErrorBanner(it) }
    ActionRow {
        targets.forEach { next ->
            val approving = next == TASK_STATUS_DONE && task.status == TASK_STATUS_SUBMITTED
            if (approving) {
                Button(enabled = !busy, onClick = { confirming = next }) {
                    Icon(Icons.Filled.CheckCircle, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(if (busy) "Saving..." else taskOverrideActionLabel(task.status, next))
                }
            } else {
                OutlinedButton(enabled = !busy, onClick = { confirming = next }) {
                    Icon(
                        Icons.Filled.AdminPanelSettings,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(if (busy) "Saving..." else taskOverrideActionLabel(task.status, next))
                }
            }
        }
    }
}

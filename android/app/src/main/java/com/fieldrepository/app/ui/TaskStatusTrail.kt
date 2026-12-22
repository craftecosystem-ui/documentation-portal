package com.fieldrepository.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AdminPanelSettings
import androidx.compose.material.icons.filled.Replay
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.fieldrepository.app.data.TaskDto
import com.fieldrepository.app.data.TaskSentBackDto
import com.fieldrepository.app.data.TaskStatusChangeDto

private fun statusChangeVerb(change: TaskStatusChangeDto): String? {
    val back = change.toStatus == TASK_STATUS_OPEN || change.toStatus == TASK_STATUS_IN_PROGRESS
    return when {
        change.toStatus == TASK_STATUS_DONE && change.fromStatus == TASK_STATUS_SUBMITTED -> "Approved"
        change.toStatus == TASK_STATUS_DONE -> "Marked done"
        change.toStatus == TASK_STATUS_CANCELLED -> "Cancelled"
        back && change.fromStatus == TASK_STATUS_SUBMITTED -> "Sent back"
        back && change.fromStatus == TASK_STATUS_DONE -> "Reopened"
        else -> null
    }
}

fun statusChangeLine(change: TaskStatusChangeDto?, status: String, assigneeId: String?): String? {
    if (change == null || change.toStatus != status) return null
    val actor = change.by
    if (actor != null && actor.id == assigneeId) return null
    val verb = statusChangeVerb(change) ?: return null
    val who = actor?.name?.trim().orEmpty()
    val date = formatTaskDate(change.at).takeIf { it != "-" }
    return listOfNotNull(if (who.isEmpty()) verb else "$verb by $who", date).joinToString(" · ")
}

fun sentBackLine(sentBack: TaskSentBackDto): String {
    val who = sentBack.by?.name?.trim().orEmpty()
    val date = formatTaskDate(sentBack.at).takeIf { it != "-" }
    return listOfNotNull(if (who.isEmpty()) "Sent back" else "Sent back by $who", date).joinToString(" · ")
}

@Composable
fun TaskStatusTrail(task: TaskDto) {
    val sentBack = task.sentBack
    if (sentBack != null) {
        val returned = sentBackLine(sentBack)
        Column(
            verticalArrangement = Arrangement.spacedBy(4.dp),
            modifier = Modifier
                .fillMaxWidth()
                .background(MaterialTheme.colorScheme.primaryContainer, MaterialTheme.shapes.small)
                .padding(horizontal = 12.dp, vertical = 10.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Icon(
                    Icons.Filled.Replay,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onPrimaryContainer,
                    modifier = Modifier.size(16.dp)
                )
                Text(
                    returned,
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onPrimaryContainer
                )
            }
            sentBack.reason?.takeIf { it.isNotBlank() }?.let { reason ->
                Text(
                    reason,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onPrimaryContainer
                )
            }
        }
        return
    }
    val line = statusChangeLine(task.statusChange, task.status, task.assigneeId) ?: return
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        Icon(
            Icons.Filled.AdminPanelSettings,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(16.dp)
        )
        Text(
            line,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

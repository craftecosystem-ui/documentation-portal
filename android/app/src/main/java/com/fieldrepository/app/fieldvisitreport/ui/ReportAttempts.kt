package com.fieldrepository.app.fieldvisitreport.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.fieldrepository.app.fieldvisitreport.data.FieldVisitReport
import com.fieldrepository.app.ui.ActionRow
import com.fieldrepository.app.ui.Text
import com.fieldrepository.app.ui.field

@Composable
private fun StatusLine(report: FieldVisitReport) {
    val (text, color) = when {
        report.pending -> ReportCopy.progressLine(report) to MaterialTheme.colorScheme.primary
        report.failed -> ReportCopy.FAILED to MaterialTheme.colorScheme.error
        else -> ReportCopy.sizeLine(report).ifEmpty { ReportCopy.READY } to MaterialTheme.field.success
    }
    Text(text, style = MaterialTheme.typography.bodySmall, color = color)
}

@Composable
internal fun ReportAttempts(
    items: List<FieldVisitReport>,
    selectedId: String?,
    onSelect: (String) -> Unit,
    hasMore: Boolean,
    loadingMore: Boolean,
    moreFailed: Boolean,
    onMore: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(modifier = modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
            ReportCopy.ATTEMPTS,
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.field.body,
            modifier = Modifier.semantics { heading() },
        )
        items.forEach { report ->
            key(report.id) {
                val chosen = report.id == selectedId
                Surface(
                    onClick = { onSelect(report.id) },
                    shape = MaterialTheme.shapes.medium,
                    color = if (chosen) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surface,
                    border = BorderStroke(1.dp, if (chosen) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant),
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .semantics { selected = chosen }
                        .testTag("report.attempt"),
                ) {
                    Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text(
                                ReportCopy.madeAt(report),
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.Medium,
                                color = MaterialTheme.colorScheme.onSurface,
                                modifier = Modifier.weight(1f),
                            )
                            if (chosen) Text(ReportCopy.VIEWING, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
                        }
                        StatusLine(report)
                        report.requestedBy?.name?.takeIf { it.isNotBlank() }?.let {
                            Text(ReportCopy.by(it), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.field.muted)
                        }
                        if (report.failed) {
                            report.error?.takeIf { it.isNotBlank() }?.let {
                                Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.field.body)
                            }
                        }
                    }
                }
            }
        }
        if (hasMore) {
            ActionRow {
                OutlinedButton(onClick = onMore, enabled = !loadingMore, modifier = Modifier.heightIn(min = 48.dp)) {
                    Text(if (loadingMore) ReportCopy.LOADING else ReportCopy.SHOW_MORE)
                }
            }
        }
        if (moreFailed) {
            Text(ReportCopy.LOAD_MORE_FAILED, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
        }
    }
}

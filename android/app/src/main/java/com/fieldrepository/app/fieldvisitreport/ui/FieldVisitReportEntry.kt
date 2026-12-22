package com.fieldrepository.app.fieldvisitreport.ui

import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Description
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.fieldrepository.app.ui.Text

val LocalFieldVisitReportOpen = compositionLocalOf<(String) -> Unit> { {} }

@Composable
fun FieldVisitReportButton(workshopId: String, modifier: Modifier = Modifier) {
    val open = LocalFieldVisitReportOpen.current
    OutlinedButton(
        onClick = { open(workshopId) },
        modifier = modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("report.open"),
    ) {
        Icon(Icons.Filled.Description, contentDescription = null, modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(8.dp))
        Text(ReportCopy.OPEN)
    }
}

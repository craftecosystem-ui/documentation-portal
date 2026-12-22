package com.fieldrepository.app.workshopsetup.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.fieldrepository.app.ui.Text
import com.fieldrepository.app.ui.field

const val PLACEHOLDER_LABEL = "Placeholder"

@Composable
fun PlaceholderBadge(modifier: Modifier = Modifier) {
    Text(
        PLACEHOLDER_LABEL,
        style = MaterialTheme.typography.labelSmall,
        color = MaterialTheme.field.onWarningContainer,
        maxLines = 1,
        modifier = modifier
            .background(MaterialTheme.field.warningContainer, CircleShape)
            .padding(horizontal = 10.dp, vertical = 3.dp),
    )
}

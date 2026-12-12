package com.fieldrepository.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.fieldrepository.app.data.MemoryOnlySignIn

@Composable
fun MemoryOnlySignInNotice(modifier: Modifier = Modifier) {
    val ink = MaterialTheme.field.onBrandTile
    Row(
        modifier = modifier
            .background(MaterialTheme.field.brandTile, RoundedCornerShape(10.dp))
            .padding(horizontal = 12.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Icon(Icons.Filled.Lock, contentDescription = null, tint = ink, modifier = Modifier.size(16.dp))
        Text(MemoryOnlySignIn.SENTENCE, color = ink, style = MaterialTheme.typography.bodySmall)
    }
}

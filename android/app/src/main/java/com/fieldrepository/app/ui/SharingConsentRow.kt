package com.fieldrepository.app.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.fieldrepository.app.data.ConsentChoice
import com.fieldrepository.app.data.CrossPortalSharingClient
import com.fieldrepository.app.data.SharingConsentCopy
import com.fieldrepository.app.data.SharingConsentDto
import com.fieldrepository.app.data.attempt
import kotlinx.coroutines.launch

@Composable
fun SharingConsentChoice(choice: ConsentChoice?, onChange: (ConsentChoice) -> Unit) {
    val context = LocalContext.current
    val client = remember { CrossPortalSharingClient.create(context) }
    var enabled by remember { mutableStateOf(false) }
    var sharedFields by remember { mutableStateOf<String?>(null) }
    val current by rememberUpdatedState(choice)
    val offer by rememberUpdatedState(onChange)
    LaunchedEffect(Unit) {
        val status = client.status()
        if (status.enabled) {
            sharedFields = status.sharedFields
            enabled = true
            if (current == null) offer(ConsentChoice())
        }
    }
    val shown = choice?.takeIf { enabled } ?: return
    AppToggle(
        label = SharingConsentCopy.LABEL,
        description = SharingConsentCopy.description(sharedFields),
        checked = shown.on,
        onCheckedChange = { onChange(shown.chosen(it)) },
    )
}

@Composable
fun SharingConsentRow(artisanId: String) {
    val context = LocalContext.current
    val client = remember { CrossPortalSharingClient.create(context) }
    val scope = rememberCoroutineScope()
    var consent by remember(artisanId) { mutableStateOf<SharingConsentDto?>(null) }
    var sharedFields by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(artisanId) {
        val status = client.status()
        if (status.enabled) {
            sharedFields = status.sharedFields
            consent = attempt { client.consent(artisanId) }.getOrNull()
        }
    }
    val current = consent ?: return
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        AppToggle(
            label = SharingConsentCopy.LABEL,
            description = SharingConsentCopy.description(sharedFields),
            checked = current.granted,
            busy = busy,
            onCheckedChange = { next ->
                busy = true
                error = null
                scope.launch {
                    attempt { client.setConsent(artisanId, next) }
                        .onSuccess { consent = it }
                        .onFailure { error = SharingConsentCopy.SAVE_FAILED }
                    busy = false
                }
            },
        )
        Text(
            SharingConsentCopy.status(current, com.fieldrepository.app.data.consentDay(current.recordedAt)),
            color = Muted,
            style = MaterialTheme.typography.bodySmall,
        )
        error?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
    }
}

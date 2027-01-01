package com.fieldrepository.app.ui

import android.Manifest
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import com.fieldrepository.app.data.ConnectivityObserver
import com.fieldrepository.app.data.LocalAlerts
import com.fieldrepository.app.data.OutboxUploadText
import com.fieldrepository.app.data.OutboxUploads
import com.fieldrepository.app.data.attempt

const val ADDRESS_NEEDS_POINT =
    "The address needs a map point. Use the location, a pin or coordinates, or clear the address fields."

@Composable
fun rememberUploadStart(): () -> Unit {
    val context = LocalContext.current
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {}
    return {
        if (LocalAlerts.permissionNeeded() && !LocalAlerts.permitted(context)) {
            val _ = attempt { ask.launch(Manifest.permission.POST_NOTIFICATIONS) }
        }
        OutboxUploads.start(context)
    }
}

@Composable
fun OutboxUploadCard(
    modifier: Modifier = Modifier,
    onSaved: () -> Unit = {},
    onEnded: (Int) -> Unit = {},
) {
    val context = LocalContext.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val tally by OutboxUploads.now.collectAsStateWithLifecycle()
    val saved by OutboxUploads.savedSoFar.collectAsStateWithLifecycle()
    val savedBefore = remember { OutboxUploads.savedSoFar.value }
    val latestSaved = rememberUpdatedState(onSaved)
    val latestEnded = rememberUpdatedState(onEnded)
    var watched by remember { mutableStateOf(false) }
    LaunchedEffect(lifecycle) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) { OutboxUploads.watch(context) }
    }
    LaunchedEffect(saved) { if (saved > savedBefore) latestSaved.value() }
    val going = (tally?.waiting ?: 0) > 0
    LaunchedEffect(going) {
        if (going) watched = true else if (watched) latestEnded.value(tally?.saved ?: 0)
    }
    val shown = tally ?: return
    if (!going && !watched) return
    val ink = MaterialTheme.field.onBrandTile
    Column(
        modifier = modifier
            .fillMaxWidth()
            .background(MaterialTheme.field.brandTile, RoundedCornerShape(12.dp))
            .padding(12.dp)
            .testTag("uploads.progress")
            .semantics { liveRegion = LiveRegionMode.Polite },
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Text(
            if (going) OutboxUploadText.title(shown) else OutboxUploadText.ended(shown),
            color = ink,
            fontWeight = FontWeight.SemiBold,
        )
        if (going) {
            FieldLinearProgressIndicator(
                progress = { shown.fraction },
                modifier = Modifier.fillMaxWidth(),
                color = FieldProgressDefaults.onBrandTileIndicator,
                trackColor = FieldProgressDefaults.onBrandTileTrack,
            )
            Text(
                OutboxUploadText.moved(shown),
                color = ink,
                style = MaterialTheme.typography.bodySmall,
            )
            Text(
                if (ConnectivityObserver.isOnline(context)) OutboxUploadText.goesOn else OutboxUploadText.waiting,
                color = ink,
                style = MaterialTheme.typography.bodySmall,
            )
        }
        OutboxUploadText.held(shown.held)?.let {
            Text(it, color = MaterialTheme.field.errorOnBrandTile, style = MaterialTheme.typography.bodySmall)
        }
    }
}

package com.fieldrepository.app.archive.ui

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import com.fieldrepository.app.archive.data.ArchiveRepository
import com.fieldrepository.app.data.attempt

object ArchiveSwitch {
    var on by mutableStateOf<Boolean?>(null)
        private set

    suspend fun check(context: Context): Boolean {
        val answer = attempt { ArchiveRepository.get(context).available() }.getOrDefault(true)
        on = answer
        return answer
    }
}

@Composable
fun ArchiveSwitchProbe() {
    val context = LocalContext.current
    LaunchedEffect(Unit) { ArchiveSwitch.check(context) }
}

@Composable
internal fun ArchiveGate(
    onUnavailable: () -> Unit,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    val context = LocalContext.current
    val leave by rememberUpdatedState(onUnavailable)
    var open by remember { mutableStateOf<Boolean?>(null) }
    LaunchedEffect(Unit) {
        val on = ArchiveSwitch.check(context)
        open = on
        if (!on) leave()
    }
    when (open) {
        true -> content()
        null -> ArchiveWaitLine(null, modifier)
        false -> Unit
    }
}

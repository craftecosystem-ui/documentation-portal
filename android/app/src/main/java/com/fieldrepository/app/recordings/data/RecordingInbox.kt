package com.fieldrepository.app.recordings.data

import android.content.Intent
import android.net.Uri
import androidx.core.content.IntentCompat
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.getAndUpdate
import kotlinx.coroutines.flow.update

object RecordingInbox {
    private val arrived = MutableStateFlow<List<Uri>>(emptyList())
    val waiting: StateFlow<List<Uri>> = arrived.asStateFlow()

    fun take(intent: Intent?) {
        if (intent == null || intent.flags and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY != 0) return
        val files = when (intent.action) {
            Intent.ACTION_SEND -> listOfNotNull(IntentCompat.getParcelableExtra(intent, Intent.EXTRA_STREAM, Uri::class.java))
            Intent.ACTION_SEND_MULTIPLE ->
                IntentCompat.getParcelableArrayListExtra(intent, Intent.EXTRA_STREAM, Uri::class.java).orEmpty().filterNotNull()
            else -> emptyList()
        }.filter { it.scheme == "content" }
        if (files.isNotEmpty()) arrived.update { it + files }
    }

    fun takeAll(): List<Uri> = arrived.getAndUpdate { emptyList() }
}

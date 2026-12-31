package com.fieldrepository.app.speech

import android.net.Uri
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.fieldrepository.app.speech.portal.SaveRecording
import com.fieldrepository.app.ui.AudioPlayer
import com.fieldrepository.app.ui.FieldLinearProgressIndicator
import com.fieldrepository.app.ui.FieldSwitch
import com.fieldrepository.app.ui.Text
import com.fieldrepository.app.ui.field
import java.io.File

internal const val SPEECH_WAITING: String = "Waiting for the connection"

internal const val SPEECH_GOES_ON: String =
    "The connection dropped. What has arrived is kept, and the download goes on by itself."

internal fun speechStageLabel(stage: SpeechPackStage): String = when (stage) {
    SpeechPackStage.LOOKING -> "Looking"
    SpeechPackStage.ABSENT -> "Not on this phone"
    SpeechPackStage.FETCHING -> "Downloading"
    SpeechPackStage.CHECKING -> "Unpacking"
    SpeechPackStage.READY -> "Ready"
}

@Composable
fun SpeechPackList(modifier: Modifier = Modifier) {
    val context = LocalContext.current.applicationContext
    LaunchedEffect(Unit) { SpeechShelf.look(context) }
    val kept = rememberKeptRecordings()
    if (SpeechShelf.packs.isEmpty() && kept.isEmpty()) return
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(16.dp)) {
        KeptRecordings(kept)
        if (SpeechShelf.packs.isEmpty()) return@Column
        Text(
            "Speech packs write while you speak, without a connection. When a pack writes, your voice stays on this phone.",
            color = MaterialTheme.field.body,
            style = MaterialTheme.typography.bodyMedium,
        )
        SpeechShelf.packs.forEach { SpeechPackCard(it) }
        Text(SPEECH_PACK_CREDIT, color = MaterialTheme.field.muted, style = MaterialTheme.typography.bodySmall)
    }
}

@Composable
private fun KeptRecordings(kept: List<File>) {
    if (kept.isEmpty()) return
    val context = LocalContext.current.applicationContext
    val account = remember { SpeechKept.account(context) } ?: return
    Text(
        "These dictations were not written down, or need checking. They stay on this phone, for your account only, until you delete them.",
        color = MaterialTheme.field.body,
        style = MaterialTheme.typography.bodyMedium,
    )
    kept.forEach { recording ->
        key(recording.path) {
            val name = speechRecordingName(speechKeptFacts(recording).spokenAt)
            Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(name, color = MaterialTheme.field.muted, style = MaterialTheme.typography.bodySmall)
                AudioPlayer(Uri.fromFile(recording), Modifier)
                WriteDownButton(account, recording, name)
                SaveRecording(recording, name)
                DeleteRecording(recording, onDelete = { SpeechKept.delete(context, account, it) }) { ask ->
                    OutlinedButton(
                        onClick = ask,
                        modifier = Modifier.semantics { contentDescription = "Delete $name" },
                    ) { Text("Delete", color = MaterialTheme.colorScheme.error) }
                }
            }
        }
    }
}

@Composable
private fun PhoneFirstSwitch(language: SpeechLanguage) {
    val context = LocalContext.current.applicationContext
    var first by remember(language) { mutableStateOf(SpeechChoice.phoneFirst(context, language)) }
    Row(
        Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text("${language.name}: write on the phone first", style = MaterialTheme.typography.bodyMedium)
            Text(
                if (first) "Also with internet." else "Only without internet, or when nothing else answers.",
                color = MaterialTheme.field.muted,
                style = MaterialTheme.typography.bodySmall,
            )
        }
        FieldSwitch(
            checked = first,
            onCheckedChange = {
                first = it
                SpeechChoice.choosePhoneFirst(context, language, it)
            },
            modifier = Modifier.semantics { contentDescription = "${language.name}: write on the phone first" },
        )
    }
}

@Composable
private fun SpeechPackCard(pack: SpeechPack) {
    val context = LocalContext.current.applicationContext
    val status = SpeechShelf.status(pack)
    val refused = status.refusedAccount != null && status.refusedAccount == SpeechKept.account(context)
    val names = SpeechShelf.languagesOf(pack).joinToString(", ") { it.name }
    val muted = MaterialTheme.field.muted
    val small = MaterialTheme.typography.bodySmall
    fun Modifier.saying(action: String) = semantics { contentDescription = "$action the speech pack for $names" }
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(names, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
            Text(
                if (status.waiting || status.lost) SPEECH_WAITING else speechStageLabel(status.stage),
                Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                color = if (status.stage == SpeechPackStage.READY) MaterialTheme.field.success else muted,
                style = small,
            )
        }
        Text(speechPackSizes(pack), color = muted, style = small)
        if (status.stage == SpeechPackStage.FETCHING || status.stage == SpeechPackStage.CHECKING) {
            FieldLinearProgressIndicator(
                progress = { if (status.total == 0L) 0f else (status.moved.toFloat() / status.total).coerceIn(0f, 1f) },
                modifier = Modifier.fillMaxWidth(),
            )
            Text("${speechSize(status.moved)} of ${speechSize(status.total)}", color = muted, style = small)
            if (status.lost) Text(SPEECH_GOES_ON, color = MaterialTheme.field.body, style = small)
        }
        status.problem?.let { Text(it, color = MaterialTheme.colorScheme.error, style = small) }
        val begun = status.stage == SpeechPackStage.ABSENT && status.moved > 0L
        if (status.stage == SpeechPackStage.ABSENT) {
            Text(
                "When the pack writes, your voice stays on this phone. It does not know the craft words the server knows.",
                color = MaterialTheme.field.body,
                style = small,
            )
        }
        if (status.stage == SpeechPackStage.READY) SpeechShelf.languagesOf(pack).forEach { PhoneFirstSwitch(it) }
        if (begun) Text("${speechSize(status.moved)} has arrived and is kept.", color = muted, style = small)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            when (status.stage) {
                SpeechPackStage.LOOKING -> Unit

                SpeechPackStage.ABSENT -> {
                    val action = when {
                        begun -> "Resume"
                        status.problem != null -> "Try again"
                        else -> "Download"
                    }
                    if (!refused) {
                        Button(onClick = { SpeechShelf.install(context, pack) }, Modifier.saying(action)) { Text(action) }
                    }
                    if (begun) {
                        OutlinedButton(
                            onClick = { SpeechShelf.stop(context, pack, keepWhatArrived = false) },
                            modifier = Modifier.saying("Cancel"),
                        ) { Text("Cancel") }
                    }
                }

                SpeechPackStage.FETCHING, SpeechPackStage.CHECKING -> {
                    if (status.lost) {
                        Button(onClick = { SpeechShelf.resume(pack) }, Modifier.saying("Resume")) { Text("Resume") }
                    } else {
                        OutlinedButton(
                            onClick = { SpeechShelf.stop(context, pack, keepWhatArrived = true) },
                            modifier = Modifier.saying("Pause"),
                        ) { Text("Pause") }
                    }
                    OutlinedButton(
                        onClick = { SpeechShelf.stop(context, pack, keepWhatArrived = false) },
                        modifier = Modifier.saying("Cancel"),
                    ) { Text("Cancel") }
                }

                SpeechPackStage.READY ->
                    OutlinedButton(onClick = { SpeechShelf.remove(context, pack) }, modifier = Modifier.saying("Remove")) {
                        Text("Remove", color = MaterialTheme.colorScheme.error)
                    }
            }
        }
    }
}

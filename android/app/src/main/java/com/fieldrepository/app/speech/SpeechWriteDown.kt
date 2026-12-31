package com.fieldrepository.app.speech

import android.content.ClipData
import android.content.ClipboardManager
import android.net.Uri
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.fieldrepository.app.data.Naming
import com.fieldrepository.app.speech.portal.SPEECH_SETTINGS
import com.fieldrepository.app.ui.AudioPlayer
import com.fieldrepository.app.ui.Text
import com.fieldrepository.app.ui.field
import kotlinx.coroutines.delay
import java.io.File
import java.time.format.DateTimeFormatter
import java.util.Locale

private const val SECOND_TAP_MILLIS = 700L

private val SPOKEN_AT = DateTimeFormatter.ofPattern("d MMM yyyy, HH:mm", Locale.ENGLISH)

private fun speechLength(seconds: Long): String = when {
    seconds == 1L -> "1 second"
    seconds < 60 -> "$seconds seconds"
    else -> "${seconds / 60} min ${seconds % 60} s"
}

internal fun speechCutOffSentence(seconds: Long): String = "A dictation of ${speechLength(seconds)} was not finished."

internal fun speechDeleteQuestion(recording: SpeechKeptFacts): String =
    "The dictation of ${SPOKEN_AT.format(recording.spokenAt.atOffset(Naming.IST))}, ${speechLength(recording.seconds)} long, goes from this phone. It cannot be brought back."

internal fun speechWrittenDownSentence(heard: SpeechHeard?, language: String?): String = when {
    heard is SpeechHeard.Words ->
        (if (heard.doubt == SpeechDoubt.ENGINE_STOPPED) "${heard.doubt.sentence} " else "") +
            "Some words may be wrong or missing. Copy the text into the field it belongs to; its first part may already be there."
    heard != null -> "Nothing was understood. The recording stays on this phone until you delete it."
    language == null -> "No speech pack is on this phone. Download one in $SPEECH_SETTINGS, then try again."
    else -> "The speech pack for $language is not on this phone. Download it in $SPEECH_SETTINGS, then try again."
}

@Composable
fun rememberCutOffDictations(account: String?): List<File> {
    if (account == null) return emptyList()
    val context = LocalContext.current.applicationContext
    LaunchedEffect(account) {
        SpeechShelf.look(context)
        SpeechKept.look(context, account)
    }
    return SpeechKept.cutOff(account)
}

@Composable
fun CutOffDictationNote(account: String?, cutOff: List<File>, modifier: Modifier = Modifier) {
    val recording = cutOff.lastOrNull()
    if (account == null || recording == null) return
    val context = LocalContext.current.applicationContext
    var writing by remember(recording) { mutableStateOf(false) }
    Surface(
        modifier.padding(horizontal = 12.dp),
        shape = MaterialTheme.shapes.medium,
        shadowElevation = 4.dp,
    ) {
        Column(Modifier.fillMaxWidth().padding(start = 14.dp, end = 14.dp, top = 10.dp, bottom = 4.dp)) {
            Text(
                speechCutOffSentence(speechKeptFacts(recording).seconds),
                Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                style = MaterialTheme.typography.bodyMedium,
            )
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                TextButton(onClick = { writing = true }) { Text("Write it down now") }
                TextButton(onClick = { SpeechKept.settle(context, account, recording) }) { Text("Keep for later") }
            }
        }
    }
    if (writing) WriteDownDialog(account, recording) { writing = false }
}

@Composable
internal fun WriteDownButton(account: String, recording: File, name: String, onEnded: () -> Unit = {}) {
    var writing by remember { mutableStateOf(false) }
    OutlinedButton(
        onClick = { writing = true },
        colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.primary),
        modifier = Modifier.semantics { contentDescription = "Write down $name now" },
    ) { Text("Write it down now") }
    if (writing) WriteDownDialog(account, recording, onEnded) { writing = false }
}

@Composable
internal fun DeleteRecording(recording: File, onDelete: (File) -> Unit, button: @Composable (ask: () -> Unit) -> Unit) {
    var asking by remember(recording) { mutableStateOf<SpeechKeptFacts?>(null) }
    button { asking = speechKeptFacts(recording) }
    val asked = asking ?: return
    var ready by remember(asked) { mutableStateOf(false) }
    LaunchedEffect(asked) {
        delay(SECOND_TAP_MILLIS)
        ready = true
    }
    AlertDialog(
        onDismissRequest = { if (ready) asking = null },
        title = { Text("Delete this recording?") },
        text = { Text(speechDeleteQuestion(asked)) },
        confirmButton = {
            TextButton(
                enabled = ready,
                onClick = {
                    asking = null
                    onDelete(recording)
                },
            ) { Text("Delete it", color = if (ready) MaterialTheme.colorScheme.error else MaterialTheme.field.muted) }
        },
        dismissButton = { TextButton(onClick = { asking = null }) { Text("Keep it") } },
    )
}

@Composable
private fun WriteDownDialog(account: String, recording: File, onEnded: () -> Unit = {}, onClosed: () -> Unit) {
    val context = LocalContext.current.applicationContext
    var partial by remember { mutableStateOf("") }
    var ended by remember { mutableStateOf(false) }
    var heard by remember { mutableStateOf<SpeechHeard?>(null) }
    var language by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(recording) {
        SpeechShelf.look(context)
        while (SpeechShelf.packs.any { SpeechShelf.status(it).stage == SpeechPackStage.LOOKING }) delay(100)
        val ready = SpeechShelf.readyTags().toList()
        val tag = speechKeptFacts(recording).tag ?: if (ready.isEmpty()) null else SpeechChoice.last(context, ready)
        language = SPEECH_LANGUAGES.firstOrNull { it.tag == tag }?.name
        if (tag != null) heard = writeDownRecording(context, tag, recording) { partial = it }
        ended = true
    }
    val words = (heard as? SpeechHeard.Words)?.text
    AlertDialog(
        onDismissRequest = {},
        title = { Text(if (!ended) "Writing it down" else if (words != null) "Written down" else "Nothing was written") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (ended) {
                    Text(
                        speechWrittenDownSentence(heard, language),
                        color = MaterialTheme.field.body,
                        style = MaterialTheme.typography.bodyMedium,
                    )
                }
                SelectionContainer { Text(words ?: partial, style = MaterialTheme.typography.bodyLarge) }
                if (ended) {
                    AudioPlayer(Uri.fromFile(recording), Modifier)
                    DeleteRecording(
                        recording,
                        onDelete = {
                            onClosed()
                            onEnded()
                            SpeechKept.delete(context, account, it)
                        },
                    ) { ask -> TextButton(onClick = ask) { Text("Delete recording", color = MaterialTheme.colorScheme.error) } }
                }
            }
        },
        confirmButton = {
            if (words != null) {
                TextButton(
                    onClick = {
                        context.getSystemService(ClipboardManager::class.java)
                            ?.setPrimaryClip(ClipData.newPlainText("Dictation", words))
                    },
                ) { Text("Copy") }
            }
        },
        dismissButton = {
            TextButton(
                onClick = {
                    onClosed()
                    if (ended) {
                        onEnded()
                        SpeechKept.settle(context, account, recording)
                    }
                },
            ) { Text(if (ended) "Close" else "Cancel") }
        },
    )
}

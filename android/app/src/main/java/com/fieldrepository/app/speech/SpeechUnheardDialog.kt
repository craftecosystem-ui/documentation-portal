package com.fieldrepository.app.speech

import android.net.Uri
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.fieldrepository.app.speech.portal.SPEECH_SETTINGS
import com.fieldrepository.app.speech.portal.SaveRecording
import com.fieldrepository.app.ui.AudioPlayer
import com.fieldrepository.app.ui.Text
import com.fieldrepository.app.ui.field

internal fun speechUnheardSentence(unheard: SpeechUnheard): String {
    val why = when {
        unheard.doubt != null -> unheard.doubt.sentence
        unheard.engineStopped -> "The speech pack stopped before it could write anything. Speak again to try another way."
        else -> "Nothing was understood."
    }
    val recording = if (unheard.recording != null) {
        "Your recording is kept on this phone, in $SPEECH_SETTINGS, until you delete it."
    } else {
        "This phone had no room to keep the recording."
    }
    return "$why $recording"
}

@Composable
fun SpeechUnheardDialog(session: SpeechSession, onSpeakAgain: () -> Unit) {
    val unheard = session.unheard ?: return
    AlertDialog(
        onDismissRequest = {},
        title = {
            Text(if (unheard.toCheck == null) "Nothing was written" else "Please check this against the recording")
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    speechUnheardSentence(unheard),
                    color = MaterialTheme.field.body,
                    style = MaterialTheme.typography.bodyMedium,
                )
                unheard.toCheck?.let { Text(it, style = MaterialTheme.typography.bodyLarge) }
                unheard.recording?.let { recording ->
                    AudioPlayer(Uri.fromFile(recording), Modifier)
                    session.account?.let { WriteDownButton(it, recording, "this dictation", onEnded = session::closeUnheard) }
                    SaveRecording(recording, speechRecordingName(speechKeptFacts(recording).spokenAt))
                    DeleteRecording(recording, onDelete = { session.deleteUnheard(it) }) { ask ->
                        TextButton(onClick = ask) { Text("Delete recording", color = MaterialTheme.colorScheme.error) }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = {
                    session.closeUnheard()
                    onSpeakAgain()
                },
            ) { Text("Speak again") }
        },
        dismissButton = {
            TextButton(onClick = { session.closeUnheard() }) { Text("Close") }
        },
    )
}

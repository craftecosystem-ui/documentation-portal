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
import com.fieldrepository.app.speech.portal.SaveRecording
import com.fieldrepository.app.ui.AudioPlayer
import com.fieldrepository.app.ui.Text
import com.fieldrepository.app.ui.field
import java.time.Instant

internal fun speechUnheardSentence(unheard: SpeechUnheard): String {
    val why = if (unheard.engineStopped) {
        "The speech pack stopped before it could write anything. Speak again to try another way."
    } else {
        "Nothing was understood."
    }
    val recording = if (unheard.recording != null) {
        "Your recording is kept on this phone. Speaking again or deleting removes it, so save it first if you need it."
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
        title = { Text("Nothing was written") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    speechUnheardSentence(unheard),
                    color = MaterialTheme.field.body,
                    style = MaterialTheme.typography.bodyMedium,
                )
                unheard.recording?.let { recording ->
                    AudioPlayer(Uri.fromFile(recording), Modifier)
                    SaveRecording(recording, speechRecordingName(Instant.ofEpochMilli(recording.lastModified())))
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = {
                    session.forgetUnheard()
                    onSpeakAgain()
                },
            ) { Text("Speak again") }
        },
        dismissButton = {
            TextButton(onClick = { session.forgetUnheard() }) {
                Text(if (unheard.recording == null) "Close" else "Delete recording")
            }
        },
    )
}

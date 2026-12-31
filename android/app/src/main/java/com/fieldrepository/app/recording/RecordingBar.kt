package com.fieldrepository.app.recording

import android.content.Context
import android.os.Build
import android.os.SystemClock
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.app.NotificationManagerCompat
import com.fieldrepository.app.data.attempt
import com.fieldrepository.app.questionnaire.ui.QuestionnaireV2Nav
import com.fieldrepository.app.questionnaire.ui.clockText
import com.fieldrepository.app.questionnaire.ui.recorderLine
import com.fieldrepository.app.ui.Text
import com.fieldrepository.app.ui.field
import kotlinx.coroutines.delay

private const val NOTICE_PERMISSION = "android.permission.POST_NOTIFICATIONS"

object RecordingNotice {
    private const val KEPT = "recording-notice"
    private const val ASKED = "asked"
    private const val ENDED_WITH_THE_APP = "endedWithTheApp"

    const val UNSEEN_OUTSIDE = "This phone shows no notification of it, so outside the app nothing shows that it records, and it ends when you close the app."
    const val ENDED_WITH_THE_APP_SENTENCE = "A recording ended when the app was closed. What was recorded is saved."

    fun endsWithTheApp(state: RecordingService.State, shows: Boolean): Boolean =
        state is RecordingService.State.Recording && !shows

    fun noteEnded(context: Context, ended: Boolean) =
        context.getSharedPreferences(KEPT, Context.MODE_PRIVATE).edit().putBoolean(ENDED_WITH_THE_APP, ended).apply()

    fun endedWithTheApp(context: Context): Boolean =
        context.getSharedPreferences(KEPT, Context.MODE_PRIVATE).getBoolean(ENDED_WITH_THE_APP, false)

    fun shows(context: Context): Boolean {
        val manager = NotificationManagerCompat.from(context)
        val channel = manager.getNotificationChannelCompat(RecordingService.CHANNEL_ID)
        return manager.areNotificationsEnabled() && channel?.importance != NotificationManagerCompat.IMPORTANCE_NONE
    }

    fun mayAsk(sdk: Int, shows: Boolean, asked: Boolean): Boolean = sdk >= Build.VERSION_CODES.TIRAMISU && !shows && !asked

    fun askNow(context: Context): Boolean {
        val kept = context.getSharedPreferences(KEPT, Context.MODE_PRIVATE)
        if (!mayAsk(Build.VERSION.SDK_INT, shows(context), kept.getBoolean(ASKED, false))) return false
        kept.edit().putBoolean(ASKED, true).apply()
        return true
    }

    fun leavingSentence(shows: Boolean): String =
        "What you have recorded is kept either way. If it goes on, a bar on every page of the app shows it and stops it" +
            if (shows) ", and so does the notification." else ". $UNSEEN_OUTSIDE"
}

@Composable
fun rememberAskForRecordingNotice(): () -> Unit {
    val context = LocalContext.current
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { }
    return remember(context, ask) {
        {
            if (RecordingNotice.askNow(context)) {
                val _ = attempt { ask.launch(NOTICE_PERMISSION) }
            }
        }
    }
}

object RecorderOnScreen {
    var count by mutableIntStateOf(0)
        private set

    @Composable
    fun Here() {
        DisposableEffect(Unit) {
            count++
            onDispose { count-- }
        }
    }
}

@Composable
fun UnseenOutsideNote(modifier: Modifier = Modifier) {
    val context = LocalContext.current
    var shows by remember { mutableStateOf(RecordingNotice.shows(context)) }
    LaunchedEffect(Unit) {
        while (true) {
            shows = RecordingNotice.shows(context)
            delay(2_000)
        }
    }
    if (!shows) Text(
        RecordingNotice.UNSEEN_OUTSIDE, color = MaterialTheme.field.warning,
        style = MaterialTheme.typography.bodySmall, modifier = modifier.testTag("recording.unseen"),
    )
}

@Composable
fun RecordingEndedNote(modifier: Modifier = Modifier) {
    val context = LocalContext.current
    var ended by remember { mutableStateOf(RecordingNotice.endedWithTheApp(context)) }
    if (!ended) return
    Surface(
        color = MaterialTheme.colorScheme.surface, shape = MaterialTheme.shapes.medium, shadowElevation = 4.dp,
        modifier = modifier.fillMaxWidth().testTag("recording.ended"),
    ) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(RecordingNotice.ENDED_WITH_THE_APP_SENTENCE, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
            OutlinedButton(onClick = {
                RecordingNotice.noteEnded(context, false)
                ended = false
            }) { Text("OK") }
        }
    }
}

fun recordingBarNeeded(state: RecordingService.State, recordersOnScreen: Int): Boolean =
    state is RecordingService.State.Recording && recordersOnScreen == 0

@Composable
fun recordingBarShown(): Boolean {
    val state by RecordingService.state.collectAsState()
    val context = LocalContext.current
    val ended = remember(context) { RecordingNotice.endedWithTheApp(context) }
    return ended || recordingBarNeeded(state, RecorderOnScreen.count)
}

@Composable
fun RecordingBar(onOpen: (() -> Unit)? = null, modifier: Modifier = Modifier) {
    RecordingEndedNote(modifier)
    val state by RecordingService.state.collectAsState()
    val recording = (state as? RecordingService.State.Recording)?.takeIf { recordingBarNeeded(it, RecorderOnScreen.count) } ?: return
    val context = LocalContext.current
    var now by remember { mutableLongStateOf(SystemClock.elapsedRealtime()) }
    LaunchedEffect(recording) {
        while (true) {
            now = SystemClock.elapsedRealtime()
            delay(500)
        }
    }
    val color = if (recording.waitsForCall) MaterialTheme.field.warning else MaterialTheme.colorScheme.error
    Surface(
        color = MaterialTheme.colorScheme.surface,
        shape = MaterialTheme.shapes.medium,
        shadowElevation = 4.dp,
        modifier = modifier.fillMaxWidth().testTag("recording.bar"),
    ) {
        Row(
            Modifier
                .fillMaxWidth()
                .heightIn(min = 56.dp)
                .clickable(onClickLabel = "Open the session") {
                    if (onOpen != null) onOpen() else QuestionnaireV2Nav.openRecording.value = recording.draft.sessionKey
                }
                .padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Box(Modifier.size(10.dp).clip(CircleShape).background(color))
            Column(Modifier.weight(1f)) {
                Text(
                    recorderLine(recording), color = color, fontWeight = FontWeight.SemiBold,
                    style = MaterialTheme.typography.bodyMedium,
                )
                recording.draft.sessionTitle?.takeIf { it.isNotBlank() }?.let {
                    Text(
                        it, color = MaterialTheme.field.body, style = MaterialTheme.typography.bodySmall,
                        maxLines = 1, overflow = TextOverflow.Ellipsis,
                    )
                }
                UnseenOutsideNote()
            }
            Text(clockText(recording.elapsedMs(now)), style = MaterialTheme.typography.bodyMedium)
            OutlinedButton(onClick = { RecordingService.stop(context, "leave") }, modifier = Modifier.testTag("recording.bar.stop")) {
                Text("Stop")
            }
        }
    }
}

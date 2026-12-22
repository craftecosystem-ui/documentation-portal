package com.fieldrepository.app.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.fieldrepository.app.analytics.ActionFiguresDto
import com.fieldrepository.app.analytics.ScreenEventsClient
import com.fieldrepository.app.analytics.ScreenFiguresDto
import com.fieldrepository.app.analytics.actionLabel
import com.fieldrepository.app.analytics.timeOnScreenText
import com.fieldrepository.app.data.ConnectivityObserver
import com.fieldrepository.app.data.attempt
import com.fieldrepository.app.data.usageCount
import com.fieldrepository.app.data.usageNowStamp
import com.fieldrepository.app.data.usageWindowStart
import kotlinx.coroutines.launch

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ScreenUsageSection(windowDays: Long, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var client by rememberSaveable { mutableStateOf(SCREEN_APPS.first().first) }
    var actions by remember { mutableStateOf<List<ActionFiguresDto>>(emptyList()) }
    var actionsRead by remember { mutableStateOf<UsageReadState>(UsageReadState.Loading) }
    var screens by remember { mutableStateOf<List<ScreenFiguresDto>>(emptyList()) }
    var total by remember { mutableIntStateOf(0) }
    var nextCursor by remember { mutableStateOf<String?>(null) }
    var notes by remember { mutableStateOf<List<String>>(emptyList()) }
    var screensRead by remember { mutableStateOf<UsageReadState>(UsageReadState.Loading) }
    var loadingMore by remember { mutableStateOf(false) }
    var online by remember { mutableStateOf(ConnectivityObserver.isOnline(context)) }
    var window by remember { mutableStateOf(usageWindowStart(windowDays) to usageNowStamp()) }

    suspend fun loadActions() {
        actionsRead = UsageReadState.Loading
        val answer = attempt { ScreenEventsClient.of(context).actions(window.first, window.second, client) }.getOrNull()
        actions = answer?.actions.orEmpty()
        actionsRead = if (answer == null) UsageReadState.Failed else UsageReadState.Answered(answer.actions.size)
    }

    suspend fun loadScreens(cursor: String?) {
        if (cursor == null) screensRead = UsageReadState.Loading else loadingMore = true
        online = ConnectivityObserver.isOnline(context)
        val answer = attempt { ScreenEventsClient.of(context).screens(window.first, window.second, client, cursor) }.getOrNull()
        loadingMore = false
        if (answer == null) {
            if (cursor == null) screensRead = UsageReadState.Failed
            return
        }
        screens = if (cursor == null) answer.screens else screens + answer.screens
        total = answer.total
        nextCursor = answer.nextCursor
        notes = answer.notes
        screensRead = UsageReadState.Answered(screens.size)
    }

    LaunchedEffect(windowDays, client) {
        window = usageWindowStart(windowDays) to usageNowStamp()
        launch { loadActions() }
        loadScreens(null)
    }

    Column(modifier = modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        PreferenceCard {
            Text(
                "Screens",
                display = true,
                color = MaterialTheme.colorScheme.onSurface,
                fontWeight = FontWeight.SemiBold,
                style = MaterialTheme.typography.titleMedium
            )
            Text(
                "Views, time on screen and actions, on web and Android.",
                color = MaterialTheme.field.muted,
                style = MaterialTheme.typography.bodySmall,
                lineHeight = 17.sp
            )
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                SCREEN_APPS.forEach { (value, label) ->
                    FilterChip(selected = client == value, onClick = { client = value }, label = { Text(label) })
                }
            }
        }

        PreferenceCard {
            Text(
                "Actions",
                display = true,
                color = MaterialTheme.colorScheme.onSurface,
                fontWeight = FontWeight.SemiBold,
                style = MaterialTheme.typography.titleMedium
            )
            usageReadNotice(actionsRead, "actions", online, "No actions in this period.")?.let { ReadLine(it) }
            if (actionsRead is UsageReadState.Failed) {
                ActionRow { OutlinedButton(onClick = { scope.launch { loadActions() } }) { Text("Try again") } }
            }
            actions.forEach { entry ->
                FigureRow(
                    label = actionLabel(entry.action),
                    value = if (entry.withheld) "—" else usageCount(entry.count ?: 0),
                    detail = entry.topScreens?.takeIf { it.isNotEmpty() }?.joinToString(" · ") { it.label.ifBlank { it.screen } }
                )
            }
        }

        PreferenceCard {
            Text(
                "Every screen",
                display = true,
                color = MaterialTheme.colorScheme.onSurface,
                fontWeight = FontWeight.SemiBold,
                style = MaterialTheme.typography.titleMedium
            )
            Text(
                "Busiest first. A dash is a hidden figure.",
                color = MaterialTheme.field.muted,
                style = MaterialTheme.typography.bodySmall
            )
            usageReadNotice(screensRead, "screens", online, "No screens in this period.")?.let { ReadLine(it) }
            if (screensRead is UsageReadState.Failed) {
                ActionRow { OutlinedButton(onClick = { scope.launch { loadScreens(null) } }) { Text("Try again") } }
            }
            screens.forEach { entry ->
                FigureRow(
                    label = entry.label.ifBlank { entry.screen },
                    value = if (entry.withheld) "—" else usageCount(entry.views ?: 0),
                    detail = if (entry.withheld) null else "Average ${timeOnScreenText(entry.avgDurationMs)}"
                )
            }
            if (screens.isNotEmpty()) {
                Text(
                    "${usageCount(screens.size)} of ${usageCount(total)} screens",
                    color = MaterialTheme.field.muted,
                    style = MaterialTheme.typography.bodySmall
                )
            }
            nextCursor?.let { cursor ->
                ActionRow {
                    OutlinedButton(enabled = !loadingMore, onClick = { scope.launch { loadScreens(cursor) } }) {
                        Text(if (loadingMore) "Loading…" else "Show more")
                    }
                }
            }
            notes.forEach {
                Text("• $it", color = MaterialTheme.field.muted, style = MaterialTheme.typography.bodySmall, lineHeight = 16.sp)
            }
        }
    }
}

@Composable
private fun ReadLine(text: String) {
    Text(
        text,
        modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
        color = MaterialTheme.field.muted,
        style = MaterialTheme.typography.bodySmall,
        lineHeight = 18.sp
    )
}

@Composable
private fun FigureRow(label: String, value: String, detail: String?) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.Top
    ) {
        Column(Modifier.weight(1f)) {
            Text(label, color = MaterialTheme.colorScheme.onSurface, style = MaterialTheme.typography.bodyMedium)
            detail?.let {
                Text(it, color = MaterialTheme.field.muted, style = MaterialTheme.typography.bodySmall, lineHeight = 16.sp)
            }
        }
        Text(
            value,
            display = true,
            color = MaterialTheme.colorScheme.onSurface,
            fontWeight = FontWeight.SemiBold,
            style = MaterialTheme.typography.titleMedium
        )
    }
}

private val SCREEN_APPS: List<Pair<String, String>> = listOf(
    "all" to "Web and Android",
    "web" to "Web",
    "android" to "Android",
)

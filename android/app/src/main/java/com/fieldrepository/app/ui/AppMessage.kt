package com.fieldrepository.app.ui

import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import kotlin.reflect.KProperty

enum class AppMessageTone { SUCCESS, ERROR }

class AppMessageState {
    var text by mutableStateOf<String?>(null)
        private set
    var tone by mutableStateOf(AppMessageTone.SUCCESS)
        private set
    var retry by mutableStateOf<(() -> Unit)?>(null)
        private set
    var heightPx by mutableIntStateOf(0)
        internal set

    fun show(text: String?, tone: AppMessageTone, retry: (() -> Unit)? = null) {
        this.text = text?.takeIf { it.isNotBlank() }
        this.tone = tone
        this.retry = retry
    }

    fun showError(text: String?, retry: (() -> Unit)? = null) = show(text, AppMessageTone.ERROR, retry)

    fun clear() = show(null, AppMessageTone.SUCCESS)

    fun fieldFilled() {
        if (tone == AppMessageTone.ERROR && speaksOfAField(text)) clear()
    }

    operator fun getValue(thisRef: Any?, property: KProperty<*>): String? = text

    operator fun setValue(thisRef: Any?, property: KProperty<*>, value: String?) =
        show(value, AppMessageTone.SUCCESS)
}

private val FIELD_MESSAGES = listOf("Fill in the highlighted field", "Fix the ", "Aadhaar number required", "Answer the Pehchan card question", "Choose the ", "Location required", ADDRESS_NEEDS_POINT)

internal fun speaksOfAField(text: String?): Boolean = text != null && FIELD_MESSAGES.any { text.startsWith(it) }

private const val SUCCESS_SHOWN_MILLIS = 5_000L

@Composable
fun KeepEndAboveMessage(state: AppMessageState, scroll: ScrollState) {
    val room = with(LocalDensity.current) { 200.dp.roundToPx() }
    LaunchedEffect(state.heightPx) {
        val height = state.heightPx
        if (height == 0) return@LaunchedEffect
        repeat(2) { withFrameNanos { } }
        if (!scroll.isScrollInProgress && scroll.maxValue - scroll.value in 1..height + room) {
            scroll.scrollTo(scroll.value + height)
            if (state.tone == AppMessageTone.ERROR && speaksOfAField(state.text)) FieldInView.again()
        }
    }
}

private val UNDER_THE_BAR = 160.dp

object FieldInView {
    internal var wanted by mutableStateOf<Any?>(null)
        private set
    internal var tries by mutableIntStateOf(0)
        private set
    internal var answered = 0

    fun ask(field: Any?) {
        wanted = field
        tries++
    }

    internal fun again() {
        tries++
    }
}

@Composable
fun Modifier.ledTo(field: Any): Modifier {
    val spot = remember { BringIntoViewRequester() }
    val tries = FieldInView.tries
    var height by remember { mutableIntStateOf(0) }
    val bar = with(LocalDensity.current) { UNDER_THE_BAR.toPx() }
    LaunchedEffect(tries) {
        if (tries == FieldInView.answered || FieldInView.wanted !== field) return@LaunchedEffect
        FieldInView.answered = tries
        withFrameNanos { }
        spot.bringIntoView(Rect(0f, -bar, 1f, height.toFloat()))
    }
    return bringIntoViewRequester(spot).onSizeChanged { height = it.height }
}

@Composable
fun FieldErrorInView(text: String) {
    val spot = remember { BringIntoViewRequester() }
    val field = with(LocalDensity.current) { (UNDER_THE_BAR + 64.dp).toPx() }
    val line = with(LocalDensity.current) { 24.dp.toPx() }
    LaunchedEffect(FieldInView.tries) {
        if (FieldInView.wanted != null) return@LaunchedEffect
        withFrameNanos { }
        spot.bringIntoView(Rect(0f, -field, 1f, line))
    }
    Text(text, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall, modifier = Modifier.bringIntoViewRequester(spot))
}

@Composable
fun AppMessageBanner(state: AppMessageState, modifier: Modifier = Modifier) {
    val text = state.text ?: return
    val error = state.tone == AppMessageTone.ERROR
    DisposableEffect(state) { onDispose { state.heightPx = 0 } }
    if (!error) {
        LaunchedEffect(text) {
            delay(SUCCESS_SHOWN_MILLIS)
            if (state.text == text) state.clear()
        }
    }
    val container = if (error) MaterialTheme.colorScheme.errorContainer else MaterialTheme.field.successContainer
    val onContainer = if (error) MaterialTheme.colorScheme.onErrorContainer else MaterialTheme.field.onSuccessContainer
    Surface(
        modifier = modifier
            .onSizeChanged { state.heightPx = it.height }
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 8.dp)
            .testTag(if (error) "app-message-error" else "app-message-success")
            .semantics { liveRegion = LiveRegionMode.Polite },
        color = container,
        contentColor = onContainer,
        shape = MaterialTheme.shapes.medium,
        shadowElevation = 4.dp,
    ) {
        Row(
            modifier = Modifier.padding(start = 14.dp, top = 6.dp, bottom = 6.dp, end = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Icon(
                if (error) Icons.Filled.ErrorOutline else Icons.Filled.CheckCircle,
                contentDescription = if (error) "Problem" else "Done",
                modifier = Modifier.size(22.dp),
            )
            Text(
                text = text,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Medium,
                modifier = Modifier.weight(1f).padding(vertical = 8.dp),
            )
            state.retry?.let { retry ->
                TextButton(onClick = { state.clear(); retry() }) {
                    Text("Try again", color = onContainer, fontWeight = FontWeight.SemiBold)
                }
            }
            IconButton(onClick = { state.clear() }) {
                Icon(Icons.Filled.Close, contentDescription = "Dismiss message")
            }
        }
    }
}

@Composable
fun LoadFailedCard(message: String, onRetry: () -> Unit, modifier: Modifier = Modifier) {
    Surface(
        modifier = modifier.fillMaxWidth().semantics { liveRegion = LiveRegionMode.Polite },
        color = MaterialTheme.colorScheme.errorContainer,
        contentColor = MaterialTheme.colorScheme.onErrorContainer,
        shape = MaterialTheme.shapes.medium,
    ) {
        Row(
            modifier = Modifier.padding(start = 14.dp, top = 6.dp, bottom = 6.dp, end = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Icon(Icons.Filled.ErrorOutline, contentDescription = null, modifier = Modifier.size(22.dp))
            Text(message, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f).padding(vertical = 8.dp))
            TextButton(onClick = onRetry) {
                Text("Try again", color = MaterialTheme.colorScheme.onErrorContainer, fontWeight = FontWeight.SemiBold)
            }
        }
    }
}

val LocalAppNotice = staticCompositionLocalOf<(String) -> Unit> { {} }

val LocalFieldFilled = staticCompositionLocalOf<() -> Unit> { {} }

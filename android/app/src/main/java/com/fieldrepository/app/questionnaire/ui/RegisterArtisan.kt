package com.fieldrepository.app.questionnaire.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.fieldrepository.app.questionnaire.data.QuestionnaireCopy
import com.fieldrepository.app.questionnaire.data.QuestionnaireV2
import com.fieldrepository.app.questionnaire.data.StepKind
import com.fieldrepository.app.questionnaire.portal.QuestionnairePortal
import com.fieldrepository.app.ui.AppToggle

data class NewArtisan(
    val name: String = "",
    val place: String = "",
    val aadhaar: String = "",
    val aadhaarNotShared: Boolean = false,
    val dos: String = "",
    val donts: String = "",
    val home: ArtisanHome = ArtisanHome(),
    val craftId: String = "",
    val craftName: String = ""
) {
    val aadhaarDigits: String get() = aadhaar.filter(Char::isDigit)
    val aadhaarWithheld: Boolean get() = aadhaarNotShared && QuestionnairePortal.AADHAAR_MAY_BE_WITHHELD
    val hasHomeAndCraft: Boolean get() = home.placed && craftId.isNotBlank()
    val valid: Boolean get() = name.isNotBlank() && place.isNotBlank() && dos.isNotBlank() && donts.isNotBlank() &&
        hasHomeAndCraft && (aadhaarWithheld || aadhaarDigits.length == 12)
}

@Composable
fun RegisterArtisanDialog(
    initial: NewArtisan = NewArtisan(),
    action: String = QuestionnaireCopy.s("artisan.register"),
    onDismiss: () -> Unit,
    onRegister: (NewArtisan) -> Unit
) {
    var form by remember { mutableStateOf(initial) }
    var tried by remember { mutableStateOf(false) }
    val opened = remember { initial }
    val leave = askingToLeave(form != opened, onDismiss)
    QuestionnairePromptContent(
        title = QuestionnaireCopy.s("artisan.register"),
        onDismiss = leave,
        content = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(value = form.name, onValueChange = { form = form.copy(name = it) }, label = { Text(QuestionnaireCopy.s("artisan.name")) }, singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(value = form.place, onValueChange = { form = form.copy(place = it) }, label = { Text(QuestionnaireCopy.s("artisan.place")) }, singleLine = true, modifier = Modifier.fillMaxWidth())
                ArtisanHomeAndCraftFields(form, showMissing = tried) { form = it }
                if (QuestionnairePortal.AADHAAR_MAY_BE_WITHHELD) {
                    AppToggle(label = QuestionnaireCopy.s("artisan.aadhaarNotShared"), checked = form.aadhaarNotShared, onCheckedChange = { form = form.copy(aadhaarNotShared = it) })
                }
                if (!form.aadhaarWithheld) OutlinedTextField(
                    value = form.aadhaar, onValueChange = { form = form.copy(aadhaar = it.filter { c -> c.isDigit() || c == ' ' }.take(14)) },
                    label = { Text(QuestionnaireCopy.s("artisan.aadhaar")) }, singleLine = true, modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(value = form.dos, onValueChange = { form = form.copy(dos = it) }, label = { Text(QuestionnaireCopy.s("artisan.dos")) }, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(value = form.donts, onValueChange = { form = form.copy(donts = it) }, label = { Text(QuestionnaireCopy.s("artisan.donts")) }, modifier = Modifier.fillMaxWidth())
                if (tried && !form.valid) Text(QuestionnaireCopy.s("artisan.incomplete"), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
            }
        },
        buttons = listOf(
            PromptButton(QuestionnaireCopy.s("session.cancel"), onClick = leave),
            PromptButton(action, primary = true) { tried = true; if (form.valid) onRegister(form) }
        )
    )
}

private data class QueuedArtisanEdit(val body: String, val artisan: NewArtisan, val localId: String?)

@Composable
internal fun QueuedArtisanFix(
    v2: QuestionnaireV2,
    clientKey: String,
    stepId: String,
    onDone: () -> Unit,
    onError: (String) -> Unit,
    save: (suspend (key: String) -> Unit) -> Unit
) {
    var queued by remember(stepId) { mutableStateOf<QueuedArtisanEdit?>(null) }
    LaunchedEffect(clientKey, stepId) {
        val step = v2.outbox.unit(clientKey)?.steps?.firstOrNull { it.id == stepId && it.kind == StepKind.ARTISAN }
        val body = step?.bodyJson
        val artisan = body?.let(QuestionnairePortal::queuedArtisan)
        if (body == null || artisan == null) {
            onError(QuestionnaireCopy.s("error.saveOnPhone"))
            onDone()
        } else {
            queued = QueuedArtisanEdit(body, artisan, step?.localArtisanId)
        }
    }
    val edit = queued ?: return
    RegisterArtisanDialog(initial = edit.artisan, action = QuestionnaireCopy.s("tray.edit"), onDismiss = onDone) { fixed ->
        onDone()
        save { key ->
            v2.outbox.replaceArtisan(key, stepId, QuestionnairePortal.fixedArtisanJson(edit.body, fixed))
            edit.localId?.let { v2.rememberLocalArtisan(it, fixed.name.trim()) }
        }
    }
}

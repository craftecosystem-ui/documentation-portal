package com.fieldrepository.app.forms

import android.content.Context
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import com.fieldrepository.app.data.attempt
import com.fieldrepository.app.questionnaire.data.FilterStore
import com.fieldrepository.app.questionnaire.data.QuestionnaireCopy
import com.fieldrepository.app.questionnaire.data.QuestionnaireV2
import com.fieldrepository.app.questionnaire.ui.FilterBar
import com.fieldrepository.app.questionnaire.ui.FilterField
import com.fieldrepository.app.questionnaire.ui.rememberKeptFilters
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.snapshotFlow
import com.fieldrepository.app.questionnaire.ui.LocalFormsScroll
import com.fieldrepository.app.questionnaire.ui.rememberKept
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.fieldrepository.app.data.ConnectivityObserver
import com.fieldrepository.app.data.Naming
import com.fieldrepository.app.data.BackgroundSync
import com.fieldrepository.app.data.UserDto
import com.fieldrepository.app.data.userMessage
import com.fieldrepository.app.questionnaire.data.QWorkshopOption
import com.fieldrepository.app.questionnaire.portal.QuestionnairePortal
import com.fieldrepository.app.questionnaire.ui.PromptButton
import com.fieldrepository.app.questionnaire.ui.PromptButtons
import com.fieldrepository.app.questionnaire.ui.QuestionnairePrompt
import com.fieldrepository.app.questionnaire.ui.QuestionnaireV2Nav
import com.fieldrepository.app.ui.FieldLinearProgressIndicator
import com.fieldrepository.app.ui.SearchableSelectField
import com.fieldrepository.app.ui.SegmentedChoice
import com.fieldrepository.app.ui.SelectOption
import com.fieldrepository.app.ui.field
import kotlinx.coroutines.launch
import okhttp3.MediaType.Companion.toMediaTypeOrNull
import okhttp3.MultipartBody
import okhttp3.RequestBody.Companion.toRequestBody
import com.fieldrepository.app.analytics.ScreenId
import com.fieldrepository.app.analytics.TrackScreen

const val XLSX_MIME = "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"

fun libraryActions(user: UserDto?): List<String> = listOfNotNull(
    FormsCopy.NEW_FORM.takeIf { FormRights.mayCreate(user) },
    FormsCopy.UPLOAD_WORKBOOK.takeIf { FormRights.mayCreate(user) },
    FormsCopy.DOWNLOAD_PRO_FORMA,
    FormsCopy.OPEN_BUNDLE.takeIf { FormRights.mayCreate(user) },
    FormsCopy.ANNEXURE.takeIf { FormRights.mayReadAnnexure(user) }
)

@Composable
fun FormRow(form: QForm, local: Boolean, refusal: String? = null, onRetry: (() -> Unit)? = null, onOpen: () -> Unit) {
    Column(
        Modifier.fillMaxWidth().heightIn(min = 48.dp).clickable(onClick = onOpen).padding(vertical = 8.dp).testTag("form-row-${form.id}"),
        verticalArrangement = Arrangement.spacedBy(2.dp)
    ) {
        Text(form.title, style = MaterialTheme.typography.bodyLarge)
        val badges = FormLibrary.badges(form) + listOfNotNull(FormsCopy.ON_PHONE.takeIf { local })
        Text((listOf(FormLibrary.counts(form)) + badges).joinToString(" · "), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.field.body)
        if (refusal != null) Text(
            FormsCopy.notSent(refusal), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error,
            modifier = Modifier.testTag("form-refused-${form.id}")
        )
    }
    if (refusal != null && onRetry != null) TextButton(onClick = onRetry, modifier = Modifier.heightIn(min = 48.dp)) { Text(FormsCopy.TRY_AGAIN) }
    HorizontalDivider(color = MaterialTheme.field.hairline)
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun FormsLibraryList(
    forms: List<QForm>,
    localForms: List<QForm>,
    user: UserDto?,
    tab: FormTab,
    kind: String?,
    online: Boolean,
    onTab: (FormTab) -> Unit,
    onKind: (String?) -> Unit,
    onAction: (String) -> Unit,
    onOpen: (QForm) -> Unit,
    othersWaiting: Int = 0,
    refusals: Map<String, String> = emptyMap(),
    onRetry: ((String) -> Unit)? = null
) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        SegmentedChoice(
            label = FormsCopy.FORMS,
            options = FormTab.visible(user).map { SelectOption(it.wire, it.label) },
            selectedValue = tab.wire
        ) { wire -> FormTab.entries.firstOrNull { it.wire == wire }?.let(onTab) }
        SearchableSelectField(
            label = FormsCopy.FORM_KIND,
            options = FormKinds.LABELS.map { (k, v) -> SelectOption(k, v) },
            selectedValue = kind.orEmpty(),
            placeholder = "All kinds",
            includeNone = true
        ) { onKind(it.ifBlank { null }) }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            libraryActions(user).forEach { action ->
                val needsSignal = action == FormsCopy.UPLOAD_WORKBOOK || action == FormsCopy.DOWNLOAD_PRO_FORMA || action == FormsCopy.ANNEXURE
                OutlinedButton(onClick = { onAction(action) }, enabled = online || !needsSignal, modifier = Modifier.heightIn(min = 48.dp)) { Text(action) }
            }
        }
        if (!online) Text(FormsCopy.NEEDS_CONNECTION + " for workbooks.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.field.muted)
        val shown = FormLibrary.tab(forms, tab, user?.id, kind)
        val local = if (tab == FormTab.MINE) localForms.filter { kind == null || it.kind == kind } else emptyList()
        if (othersWaiting > 0) Text(
            FormsCopy.heldForOthers(othersWaiting),
            color = MaterialTheme.field.onWarningContainer,
            style = MaterialTheme.typography.bodySmall,
            modifier = Modifier.fillMaxWidth().testTag("forms.others")
                .background(MaterialTheme.field.warningContainer, RoundedCornerShape(12.dp)).padding(12.dp)
        )
        if (shown.isEmpty() && local.isEmpty()) Text(FormsCopy.NO_FORMS, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.field.muted)
        local.forEach { form -> FormRow(form, local = true, refusals[form.id], onRetry?.let { { it(form.id) } }) { onOpen(form) } }
        shown.forEach { form -> FormRow(form, local = false, refusals[form.id], onRetry?.let { { it(form.id) } }) { onOpen(form) } }
    }
}

@Composable
fun FormsTab(
    user: UserDto?,
    onStartSession: ((questionnaireId: String) -> Unit)?,
    onError: (String) -> Unit
) {
    val context = LocalContext.current
    val v2 = remember { FormsV2.get(context) }
    val scope = rememberCoroutineScope()
    var openId by rememberKept("forms.openId") { null as String? }
    var annexureOpen by rememberKept("forms.annexureOpen") { false }
    var tab by rememberKept("forms.tab") { FormTab.MINE }
    var kind by rememberKept("forms.kind") { null as String? }
    var forms by rememberKept("forms.rows") { emptyList<QForm>() }
    var localForms by rememberKept("forms.localRows") { emptyList<QForm>() }
    var othersWaiting by remember { mutableIntStateOf(0) }
    var refusals by remember { mutableStateOf(emptyMap<String, String>()) }
    var workshops by rememberKept("forms.workshops") { emptyList<QWorkshopOption>() }
    val pageScroll = LocalFormsScroll.current
    var listScrollAt by rememberKept("forms.listScrollAt") { 0 }
    fun openForm(id: String) {
        listScrollAt = pageScroll?.value ?: 0
        openId = id
    }
    LaunchedEffect(openId == null) {
        val scroll = pageScroll ?: return@LaunchedEffect
        if (openId != null) { scroll.scrollTo(0); return@LaunchedEffect }
        val target = listScrollAt
        if (target <= 0) return@LaunchedEffect
        withTimeoutOrNull(4_000) { snapshotFlow { scroll.maxValue }.first { it >= target } }
        scroll.scrollTo(target.coerceAtMost(scroll.maxValue))
        listScrollAt = 0
    }
    var loading by remember { mutableStateOf(true) }
    var refresh by remember { mutableIntStateOf(0) }
    val creating by FormsNav.newForm.collectAsState()
    var message by remember { mutableStateOf<String?>(null) }
    val online = ConnectivityObserver.isOnline(context)
    val received by FormBundleInbox.pending.collectAsState()
    val sessionsV2 = remember { QuestionnaireV2.get(context) }
    val (formFilters, setFormFilters) = rememberKeptFilters(sessionsV2, FilterStore.FORMS)

    LaunchedEffect(refresh, formFilters, user?.id) {
        loading = true
        val narrowed = !formFilters.isEmpty
        val fetched = attempt { v2.api.forms(activeOnly = false, filters = formFilters.without("kind").toParams()) }.getOrNull()
        if (fetched != null && user != null && !narrowed) v2.cache.putList(user.id, fetched)
        forms = fetched ?: v2.cache.read(user?.id)?.forms.orEmpty()
        localForms = v2.outbox.localForms(user?.id)
        othersWaiting = v2.outbox.othersWaiting(user?.id)
        refusals = v2.outbox.refusals(user?.id)
        if (workshops.isEmpty()) workshops = attempt { QuestionnairePortal.workshops(context) }.getOrDefault(emptyList())
        loading = false
    }

    suspend fun sendNow() {
        BackgroundSync.requestSoon(context)
        if (ConnectivityObserver.isOnline(context)) { val _ = attempt { v2.sync() } }
    }

    val upload = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        uri ?: return@rememberLauncherForActivityResult
        scope.launch {
            attempt { v2.api.uploadWorkbook(workbookPart(context, uri)) }
                .onSuccess { report -> message = FormsCopy.UPLOADED; refresh++; report.questionnaire?.id?.let { openForm(it) } }
                .onFailure { onError(errorText(it, "Couldn't upload that workbook.")) }
        }
    }
    val openBundle = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        uri ?: return@rememberLauncherForActivityResult
        FormBundleInbox.pending.value = FormBundleInbox.receive(context, uri)
    }

    val id = openId
    TrackScreen(
        when {
            id != null -> ScreenId.QUESTIONNAIRE_FORM
            annexureOpen -> ScreenId.QUESTIONNAIRE_WORKSHOP_ANNEXURE
            else -> null
        }
    )
    when {
        id != null -> FormDetailScreen(
            v2 = v2, user = user, formId = id, workshops = workshops,
            onBack = { openId = null; refresh++ },
            onOpenForm = { openId = it },
            onOpenSession = { sessionId -> QuestionnaireV2Nav.openServerSession.value = sessionId },
            onError = onError,
            onStartSession = onStartSession
        )
        annexureOpen -> WorkshopAnnexureScreen(v2, workshops, onBack = { annexureOpen = false }, onError = onError)
        else -> Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            if (loading) FieldLinearProgressIndicator(Modifier.fillMaxWidth())
            message?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.field.body) }
            FilterBar(
                formFilters, setFormFilters, QuestionnaireCopy.t("filterSearchForms"),
                options = { facet, q, ids -> sessionsV2.filterOptions(facet, q, ids) },
                fields = FilterField.FORMS.filterNot { it == FilterField.KIND }
            )
            FormsLibraryList(
                forms = forms, localForms = localForms, user = user, tab = tab, kind = kind, online = online,
                onTab = { tab = it }, onKind = { kind = it },
                onAction = { action ->
                    when (action) {
                        FormsCopy.NEW_FORM -> FormsNav.newForm.value = true
                        FormsCopy.UPLOAD_WORKBOOK -> upload.launch(arrayOf(XLSX_MIME, "application/octet-stream"))
                        FormsCopy.OPEN_BUNDLE -> openBundle.launch(arrayOf("*/*"))
                        FormsCopy.ANNEXURE -> annexureOpen = true
                        FormsCopy.DOWNLOAD_PRO_FORMA -> scope.launch {
                            attempt {
                                FormDownloads.save(
                                    context, v2.api.proForma(), XLSX_MIME,
                                    Naming.exportFilename(entity = "Questionnaire", what = "Pro-Forma", ext = "xlsx", dated = false, portal = "FieldRepository")
                                )
                            }.onSuccess { message = FormsCopy.SAVED_TO }.onFailure { onError(errorText(it, "Couldn't download the pro-forma.")) }
                        }
                    }
                },
                onOpen = { openForm(it.id) },
                othersWaiting = othersWaiting,
                refusals = refusals,
                onRetry = { formId ->
                    scope.launch {
                        v2.outbox.retryForm(formId, user?.id)
                        sendNow()
                        refresh++
                    }
                }
            )
        }
    }

    if (creating && FormRights.mayCreate(user)) NewFormDialog(onDismiss = { FormsNav.newForm.value = false }) { body ->
        FormsNav.newForm.value = false
        scope.launch {
            val created = if (ConnectivityObserver.isOnline(context)) attempt { v2.api.createForm(java.util.UUID.randomUUID().toString(), body) }.getOrNull() else null
            if (created != null) { refresh++; openForm(created.id) }
            else attempt { v2.outbox.queueForm(body, user?.id) }
                .onSuccess { localId -> refresh++; openForm(localId); sendNow(); refresh++ }
                .onFailure { onError("Couldn't save that on this phone.") }
        }
    }

    received?.let { r ->
        ReceivedFormPrompt(
            received = if (FormRights.mayCreate(user)) r else r.copy(bundle = null, refusal = r.refusal ?: FormsCopy.MAY_NOT_ADD),
            onDismiss = { FormBundleInbox.pending.value = null },
            onAdd = { bundle ->
                FormBundleInbox.pending.value = null
                scope.launch {
                    val localId = v2.outbox.queueBundle(bundle, user?.id)
                    if (localId == null) message = FormsCopy.BUNDLE_ALREADY
                    else {
                        message = FormsCopy.BUNDLE_ADDED
                        sendNow()
                        refresh++
                    }
                }
            }
        )
    }
}

@Composable
fun AnnexureView(annexure: QAnnexure) {
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (annexure.groups.isEmpty()) Text(FormsCopy.NO_ANNEXURE, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.field.muted)
        annexure.groups.forEach { group ->
            Text(group.label.ifBlank { FormKinds.label(group.kind) }, style = MaterialTheme.typography.titleMedium)
            group.forms.forEach { form ->
                Text(AnnexureModel.formLine(form), style = MaterialTheme.typography.bodyLarge)
                form.sections.forEach { section ->
                    Text("${section.code} · ${section.title}", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.field.body)
                    section.questions.forEach { q ->
                        Text("${q.displayCode}  ${q.prompt}", style = MaterialTheme.typography.bodyMedium)
                        q.answers.forEach { a -> Text("${a.subject}: ${a.text}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.field.body) }
                    }
                }
                HorizontalDivider(color = MaterialTheme.field.hairline)
            }
        }
    }
}

object AnnexureModel {
    fun formLine(form: QAnnexureForm): String = "${form.title} · ${form.sessionCount} ${if (form.sessionCount == 1) "session" else "sessions"}"

    fun answerCount(annexure: QAnnexure): Int = annexure.groups.sumOf { g -> g.forms.sumOf { f -> f.sections.sumOf { s -> s.questions.sumOf { it.answers.size } } } }
}

@Composable
fun WorkshopAnnexureScreen(v2: FormsV2, workshops: List<QWorkshopOption>, onBack: () -> Unit, onError: (String) -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var workshopId by remember { mutableStateOf("") }
    var annexure by remember { mutableStateOf<QAnnexure?>(null) }
    var message by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(workshopId) {
        annexure = null
        if (workshopId.isBlank()) return@LaunchedEffect
        annexure = attempt { v2.api.annexure(workshopId) }.getOrElse { onError(errorText(it, FormsCopy.NEEDS_CONNECTION)); null }
    }
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        androidx.compose.material3.TextButton(onClick = onBack) { Text("‹ " + FormsCopy.FORMS) }
        Text(FormsCopy.ANNEXURE, style = MaterialTheme.typography.titleLarge)
        SearchableSelectField(
            label = "Workshop", options = workshops.map { SelectOption(it.id, it.title, it.place) },
            selectedValue = workshopId, includeNone = false, searchable = true
        ) { workshopId = it }
        message?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.field.body) }
        val a = annexure
        if (workshopId.isNotBlank() && a == null) FieldLinearProgressIndicator(Modifier.fillMaxWidth())
        if (a != null) {
            PromptButtons(listOf(PromptButton(FormsCopy.DOWNLOAD_ANNEXURE, primary = true) {
                scope.launch {
                    attempt { FormDownloads.save(context, v2.api.annexureText(workshopId), "text/plain") }
                        .onSuccess { message = FormsCopy.SAVED_TO }.onFailure { onError(errorText(it, FormsCopy.NEEDS_CONNECTION)) }
                }
            }))
            AnnexureView(a)
        }
    }
}

@Composable
fun ReceivedFormPrompt(received: FormBundleInbox.Received, onDismiss: () -> Unit, onAdd: (FormBundle) -> Unit) {
    val bundle = received.bundle
    if (bundle == null) {
        QuestionnairePrompt(
            title = FormsCopy.P17_TITLE,
            body = received.refusal ?: "That file could not be read.",
            buttons = listOf(PromptButton("OK", primary = true, onClick = onDismiss)),
            onDismiss = onDismiss
        )
        return
    }
    QuestionnairePrompt(
        title = FormsCopy.P17_TITLE,
        body = FormsCopy.p17(null, bundle.form.title, bundle.sections.size) + " You'll be its author.",
        buttons = listOf(PromptButton(FormsCopy.NOT_NOW, onClick = onDismiss), PromptButton(FormsCopy.ADD, primary = true) { onAdd(bundle) }),
        onDismiss = onDismiss
    )
}

@Composable
fun NewFormDialog(onDismiss: () -> Unit, onCreate: (QFormCreate) -> Unit) {
    var title by remember { mutableStateOf("") }
    var description by remember { mutableStateOf("") }
    var kind by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(FormsCopy.NEW_FORM, style = MaterialTheme.typography.titleLarge) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(title, { title = it.take(220) }, label = { Text(FormsCopy.FORM_TITLE) }, singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(description, { description = it.take(2000) }, label = { Text(FormsCopy.FORM_DESCRIPTION) }, modifier = Modifier.fillMaxWidth())
                SearchableSelectField(
                    label = FormsCopy.FORM_KIND, options = FormKinds.LABELS.map { (k, v) -> SelectOption(k, v) },
                    selectedValue = kind, placeholder = FormKinds.NOT_STATED, includeNone = true
                ) { kind = it }
            }
        },
        confirmButton = {
            PromptButtons(listOf(
                PromptButton(FormsCopy.CANCEL, onClick = onDismiss),
                PromptButton(FormsCopy.CREATE, primary = true) {
                    if (title.isNotBlank()) onCreate(QFormCreate(title.trim(), description.trim().ifBlank { null }, kind.ifBlank { null }))
                }
            ))
        }
    )
}

fun workbookPart(context: Context, uri: Uri): MultipartBody.Part {
    val bytes = context.contentResolver.openInputStream(uri)?.use { it.readBytes() } ?: throw IllegalStateException("Couldn't read that file.")
    val name = attempt {
        context.contentResolver.query(uri, arrayOf(android.provider.OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c -> if (c.moveToFirst()) c.getString(0) else null }
    }.getOrNull() ?: "workbook.xlsx"
    return workbookPartOf(bytes, name)
}

fun workbookPartOf(bytes: ByteArray, name: String): MultipartBody.Part =
    MultipartBody.Part.createFormData("file", Naming.asciiLeaf(name, "workbook.xlsx"), bytes.toRequestBody(XLSX_MIME.toMediaTypeOrNull()))

fun errorText(error: Throwable, fallback: String): String =
    error.userMessage(fallback)

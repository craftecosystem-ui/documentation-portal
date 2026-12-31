package com.fieldrepository.app.workshopsetup.ui

import android.net.ConnectivityManager
import android.net.Network
import android.os.Handler
import android.os.Looper
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.fieldrepository.app.analytics.ScreenAction
import com.fieldrepository.app.analytics.trackAction
import com.fieldrepository.app.data.ConnectivityObserver
import com.fieldrepository.app.data.LocationRequest
import com.fieldrepository.app.data.attempt
import com.fieldrepository.app.data.userMessage
import com.fieldrepository.app.ui.ActionRow
import com.fieldrepository.app.ui.LoadFailedCard
import com.fieldrepository.app.ui.Text
import com.fieldrepository.app.ui.KeptPlace
import com.fieldrepository.app.ui.StatedPlace
import com.fieldrepository.app.workshopsetup.data.SetupDraftFile
import com.fieldrepository.app.workshopsetup.data.SetupPersonDto
import com.fieldrepository.app.workshopsetup.data.SetupPreviewDto
import com.fieldrepository.app.workshopsetup.data.SetupResultDto
import com.fieldrepository.app.workshopsetup.data.SetupSourceQuestionnaireDto
import com.fieldrepository.app.workshopsetup.data.SetupSourceWorkshopDto
import com.fieldrepository.app.workshopsetup.data.SetupSourcesDto
import com.fieldrepository.app.workshopsetup.data.SetupStep
import com.fieldrepository.app.workshopsetup.data.WorkshopSetupApi
import com.fieldrepository.app.workshopsetup.data.WorkshopSetupDraft
import com.fieldrepository.app.workshopsetup.data.WorkshopSetupRules
import com.fieldrepository.app.workshopsetup.data.reusedSetupKey
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.launch
import kotlinx.serialization.json.Json
import java.util.concurrent.atomic.AtomicBoolean

private val setupStateJson = Json { ignoreUnknownKeys = true; explicitNulls = false }

private val DraftSaver: Saver<WorkshopSetupDraft, String> = Saver(
    save = { setupStateJson.encodeToString(WorkshopSetupDraft.serializer(), it) },
    restore = { attempt { setupStateJson.decodeFromString(WorkshopSetupDraft.serializer(), it) }.getOrNull() },
)

private val ResultSaver: Saver<SetupResultDto?, String> = Saver(
    save = { it?.let { result -> setupStateJson.encodeToString(SetupResultDto.serializer(), result) } },
    restore = { attempt { setupStateJson.decodeFromString(SetupResultDto.serializer(), it) }.getOrNull() },
)

private const val SEARCH_DELAY_MS = 300L
private const val SAVE_DELAY_MS = 400L

object WorkshopSetupCopy {
    const val TITLE = "Set up a field visit"
    const val SUMMARY = "The workshop, its questionnaire, team and announcement in one go."
    const val BACK = "Back"
    const val NEXT = "Next"
    const val SUBMIT = "Set up the visit"
    const val SUBMITTING = "Setting up…"
    const val SOURCES_FAILED = "Couldn't load workshops and questionnaires."
    const val PEOPLE_FAILED = "Couldn't load people."
    const val SUBMIT_FAILED = "Couldn't set up the visit. Try again."
    const val COPY_FAILED = "Couldn't copy that team."
    const val PREVIEW_FAILED = "Couldn't prepare the preview."
    const val RESTORED = "Restored your unsaved draft."
    const val START_OVER = "Start over"

    fun stepLine(index: Int, total: Int, label: String): String = "Step ${index + 1} of $total · $label"
}

@OptIn(FlowPreview::class)
@Composable
fun WorkshopSetupScreen(
    api: WorkshopSetupApi,
    selfId: String?,
    anyone: Boolean,
    placeStep: @Composable (location: LocationRequest?, kept: MutableState<StatedPlace>, onChange: (LocationRequest?) -> Unit, showError: Boolean) -> Unit,
    onOpenWorkshop: (String) -> Unit,
    unsavedGuard: @Composable (dirty: Boolean, keep: () -> Unit, discard: () -> Unit) -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val steps = SetupStep.entries
    var draft by rememberSaveable(stateSaver = DraftSaver) { mutableStateOf(WorkshopSetupRules.newDraft()) }
    var stepIndex by rememberSaveable { mutableIntStateOf(0) }
    var dirty by rememberSaveable { mutableStateOf(false) }
    var storedChecked by rememberSaveable { mutableStateOf(false) }
    var restored by rememberSaveable { mutableStateOf(false) }
    var result by rememberSaveable(stateSaver = ResultSaver) { mutableStateOf<SetupResultDto?>(null) }
    var alreadyId by rememberSaveable { mutableStateOf<String?>(null) }
    var alreadyTitle by rememberSaveable { mutableStateOf("") }
    var directorySearch by rememberSaveable { mutableStateOf("") }
    var workshopSearch by rememberSaveable { mutableStateOf("") }
    var questionnaireSearch by rememberSaveable { mutableStateOf("") }
    var problem by remember { mutableStateOf<String?>(null) }
    var showErrors by remember { mutableStateOf(false) }
    var submitting by remember { mutableStateOf(false) }
    var sources by remember { mutableStateOf<SetupSourcesDto?>(null) }
    var sourcesError by remember { mutableStateOf<String?>(null) }
    var sourcesAttempt by remember { mutableIntStateOf(0) }
    var foundWorkshops by remember { mutableStateOf<List<SetupSourceWorkshopDto>>(emptyList()) }
    var foundQuestionnaires by remember { mutableStateOf<List<SetupSourceQuestionnaireDto>>(emptyList()) }
    var workshopSearchFailed by remember { mutableStateOf(false) }
    var questionnaireSearchFailed by remember { mutableStateOf(false) }
    var directory by remember { mutableStateOf<List<SetupPersonDto>?>(null) }
    var directoryError by remember { mutableStateOf<String?>(null) }
    var directoryAttempt by remember { mutableIntStateOf(0) }
    var copy by remember { mutableStateOf(CopyState()) }
    var preview by remember { mutableStateOf(PreviewState()) }
    var copyGeneration by remember { mutableIntStateOf(0) }
    val draftFile = remember(selfId) { selfId?.let { SetupDraftFile(context, it) } }

    val workshopsCapped = sources?.let { it.workshopsTotal > it.workshops.size } == true
    val questionnairesCapped = sources?.let { (it.questionnairesTotal ?: 0) > it.questionnaires.size } == true
    val workshopList = remember(sources, foundWorkshops) {
        sources?.let { WorkshopSetupRules.mergedById(it.workshops, foundWorkshops) { workshop -> workshop.id } }
    }
    val questionnaireList = remember(sources, foundQuestionnaires) {
        sources?.let { WorkshopSetupRules.mergedById(it.questionnaires, foundQuestionnaires) { form -> form.id } }
    }

    LaunchedEffect(draftFile) {
        val file = draftFile ?: return@LaunchedEffect
        if (!storedChecked) {
            storedChecked = true
            if (!dirty && result == null) {
                file.load()?.let { stored ->
                    draft = stored.draft
                    stepIndex = stored.step.coerceIn(0, steps.lastIndex)
                    dirty = true
                    restored = true
                }
            }
        }
        snapshotFlow { if (dirty && result == null && alreadyId == null) draft to stepIndex else null }
            .debounce(SAVE_DELAY_MS)
            .collect { kept -> if (kept != null) file.save(kept.first, kept.second) else file.clear() }
    }

    LaunchedEffect(sourcesAttempt) {
        sourcesError = null
        attempt { api.sources(null) }
            .onSuccess { sources = it }
            .onFailure { sourcesError = it.userMessage(WorkshopSetupCopy.SOURCES_FAILED) }
    }

    LaunchedEffect(directorySearch, directoryAttempt) {
        if (directorySearch.isNotEmpty()) delay(SEARCH_DELAY_MS)
        attempt { api.directory(directorySearch.trim().ifEmpty { null }) }
            .onSuccess {
                directory = it
                directoryError = null
            }
            .onFailure { directoryError = it.userMessage(WorkshopSetupCopy.PEOPLE_FAILED) }
    }

    LaunchedEffect(workshopSearch, workshopsCapped) {
        val term = workshopSearch.trim()
        workshopSearchFailed = false
        if (term.isEmpty() || !workshopsCapped) return@LaunchedEffect
        delay(SEARCH_DELAY_MS)
        attempt { api.sources(term) }
            .onSuccess { answer -> foundWorkshops = WorkshopSetupRules.mergedById(foundWorkshops, answer.workshops) { it.id } }
            .onFailure { workshopSearchFailed = true }
    }

    LaunchedEffect(questionnaireSearch, questionnairesCapped) {
        val term = questionnaireSearch.trim()
        questionnaireSearchFailed = false
        if (term.isEmpty() || !questionnairesCapped) return@LaunchedEffect
        delay(SEARCH_DELAY_MS)
        attempt { api.sources(term) }
            .onSuccess { answer ->
                foundQuestionnaires = WorkshopSetupRules.mergedById(foundQuestionnaires, answer.questionnaires) { it.id }
            }
            .onFailure { questionnaireSearchFailed = true }
    }

    OnConnectionBack(enabled = sourcesError != null) { sourcesAttempt += 1 }
    OnConnectionBack(enabled = directoryError != null) { directoryAttempt += 1 }

    fun update(next: WorkshopSetupDraft) {
        draft = next
        dirty = true
        problem = null
    }

    fun copyFrom(workshopId: String) {
        copyGeneration += 1
        val generation = copyGeneration
        if (workshopId.isEmpty()) {
            copy = CopyState()
            update(
                WorkshopSetupRules.withTeam(
                    draft.copy(copyFromWorkshopId = "", copiedRemoved = false),
                    WorkshopSetupRules.withoutCopiedTeam(draft.team),
                    selfId,
                    anyone,
                )
            )
            return
        }
        copy = CopyState(loading = true)
        scope.launch {
            attempt { api.sourceRoster(workshopId) }
                .onSuccess { answer ->
                    if (generation != copyGeneration) return@onSuccess
                    copy = CopyState()
                    update(
                        WorkshopSetupRules.withTeam(
                            draft.copy(copyFromWorkshopId = workshopId, copiedRemoved = false),
                            WorkshopSetupRules.withCopiedTeam(draft.team, answer.roster),
                            selfId,
                            anyone,
                        )
                    )
                }
                .onFailure { failure ->
                    if (generation == copyGeneration) copy = CopyState(error = failure.userMessage(WorkshopSetupCopy.COPY_FAILED))
                }
        }
    }

    fun showPreview() {
        preview = PreviewState(loading = true)
        scope.launch {
            attempt { api.preview(WorkshopSetupRules.previewBody(draft)) }
                .onSuccess { preview = PreviewState(preview = it) }
                .onFailure { preview = PreviewState(error = it.userMessage(WorkshopSetupCopy.PREVIEW_FAILED)) }
        }
    }

    fun next() {
        val said = WorkshopSetupRules.problem(steps[stepIndex], draft)
        if (said != null) {
            problem = said
            showErrors = true
            return
        }
        showErrors = false
        stepIndex = (stepIndex + 1).coerceAtMost(steps.lastIndex)
    }

    fun submit() {
        if (submitting) return
        val first = WorkshopSetupRules.firstProblem(draft)
        if (first != null) {
            stepIndex = first.first.ordinal
            problem = first.second
            showErrors = true
            return
        }
        val body = WorkshopSetupRules.body(draft) ?: return
        suspend fun openExisting() {
            attempt { api.setUpByKey(body.clientKey) }
                .onSuccess { found ->
                    draftFile?.clear()
                    alreadyId = found.workshop.id
                    alreadyTitle = found.workshop.title.orEmpty()
                    dirty = false
                    restored = false
                }
                .onFailure { problem = WorkshopSetupCopy.SUBMIT_FAILED }
        }
        submitting = true
        problem = null
        scope.launch {
            attempt { api.setUp(body, body.clientKey) }
                .onSuccess { answer ->
                    draftFile?.clear()
                    result = answer
                    dirty = false
                    restored = false
                    if (answer.announced > 0) trackAction(ScreenAction.SHARE)
                }
                .onFailure { failure ->
                    if (failure.reusedSetupKey()) {
                        openExisting()
                    } else {
                        problem = failure.userMessage(WorkshopSetupCopy.SUBMIT_FAILED)
                    }
                }
            submitting = false
        }
    }

    fun startAgain() {
        draft = WorkshopSetupRules.newDraft()
        result = null
        alreadyId = null
        alreadyTitle = ""
        stepIndex = 0
        dirty = false
        restored = false
        problem = null
        showErrors = false
        copy = CopyState()
        preview = PreviewState()
    }

    fun keepDraft() {
        if (dirty && result == null && alreadyId == null) draftFile?.save(draft, stepIndex)
    }

    fun discardDraft() {
        draftFile?.clear()
        startAgain()
    }

    unsavedGuard(dirty && result == null && alreadyId == null, { keepDraft() }, { discardDraft() })

    val existingId = alreadyId
    if (existingId != null) {
        SetupAlreadyDoneCard(
            title = alreadyTitle,
            onOpenWorkshop = { onOpenWorkshop(existingId) },
            onAnother = { startAgain() },
        )
        return
    }

    val finished = result
    if (finished != null) {
        SetupDoneCard(
            result = finished,
            placeholderName = if (draft.placeholderOn) draft.placeholderName.trim() else null,
            onOpenWorkshop = { onOpenWorkshop(finished.workshop.id) },
            onAnother = { startAgain() },
        )
        return
    }

    Column(verticalArrangement = Arrangement.spacedBy(16.dp), modifier = Modifier.fillMaxWidth()) {
        Text(WorkshopSetupCopy.SUMMARY, color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)
        if (restored) {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                Text(
                    WorkshopSetupCopy.RESTORED,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.weight(1f),
                )
                TextButton(onClick = { discardDraft() }, modifier = Modifier.heightIn(min = 48.dp)) {
                    Text(WorkshopSetupCopy.START_OVER)
                }
            }
        }
        SetupStepper(steps = steps, current = stepIndex)
        sourcesError?.let { LoadFailedCard(it, onRetry = { sourcesAttempt += 1 }) }
        ElevatedCard(
            colors = CardDefaults.elevatedCardColors(containerColor = MaterialTheme.colorScheme.surface),
            shape = RoundedCornerShape(16.dp),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(modifier = Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                Text(steps[stepIndex].label, display = true, style = MaterialTheme.typography.titleLarge, color = MaterialTheme.colorScheme.onSurface)
                when (steps[stepIndex]) {
                    SetupStep.VISIT -> SetupVisitStep(draft = draft, showErrors = showErrors, onChange = ::update)
                    SetupStep.PLACE -> key(draft.clientKey) {
                        val kept = remember { KeptPlace({ draft.statedPlace }, { update(draft.copy(statedPlace = it)) }) }
                        placeStep(draft.location, kept, { update(draft.copy(location = it)) }, showErrors)
                    }
                    SetupStep.CRAFTS -> SetupCraftsStep(draft = draft, crafts = sources?.crafts.orEmpty(), onChange = ::update)
                    SetupStep.QUESTIONNAIRE -> SetupQuestionnaireStep(
                        draft = draft,
                        questionnaires = questionnaireList,
                        shown = sources?.questionnaires?.size ?: 0,
                        total = sources?.questionnairesTotal ?: 0,
                        search = questionnaireSearch,
                        searchFailed = questionnaireSearchFailed,
                        onSearch = { questionnaireSearch = it },
                        onChange = ::update,
                    )
                    SetupStep.TEAM -> SetupTeamStep(
                        draft = draft,
                        selfId = selfId,
                        anyone = anyone,
                        workshops = workshopList,
                        workshopsShown = sources?.workshops?.size ?: 0,
                        workshopsTotal = sources?.workshopsTotal ?: 0,
                        workshopSearch = workshopSearch,
                        workshopSearchFailed = workshopSearchFailed,
                        directory = directory,
                        directoryError = directoryError,
                        directorySearch = directorySearch,
                        copy = copy,
                        onCopyFrom = ::copyFrom,
                        onWorkshopSearch = { workshopSearch = it },
                        onDirectorySearch = { directorySearch = it },
                        onDirectoryRetry = { directoryAttempt += 1 },
                        onChange = ::update,
                    )
                    SetupStep.INTERVIEWEE -> SetupIntervieweeStep(
                        draft = draft,
                        crafts = sources?.crafts.orEmpty(),
                        showErrors = showErrors,
                        onChange = ::update,
                    )
                    SetupStep.ANNOUNCE -> SetupAnnounceStep(
                        draft = draft,
                        selfId = selfId,
                        anyone = anyone,
                        directory = directory,
                        preview = preview,
                        onPreview = ::showPreview,
                        onChange = ::update,
                    )
                }
            }
        }
        problem?.let { SetupError(it) }
        ActionRow {
            if (stepIndex > 0) {
                OutlinedButton(
                    onClick = { problem = null; showErrors = false; stepIndex -= 1 },
                    enabled = !submitting,
                    modifier = Modifier.heightIn(min = 48.dp),
                ) { Text(WorkshopSetupCopy.BACK) }
            }
            Button(
                onClick = { if (stepIndex < steps.lastIndex) next() else submit() },
                enabled = !submitting,
                modifier = Modifier.heightIn(min = 48.dp),
            ) {
                Text(
                    when {
                        stepIndex < steps.lastIndex -> WorkshopSetupCopy.NEXT
                        submitting -> WorkshopSetupCopy.SUBMITTING
                        else -> WorkshopSetupCopy.SUBMIT
                    }
                )
            }
        }
    }
}

@Composable
private fun OnConnectionBack(enabled: Boolean, onBack: () -> Unit) {
    val context = LocalContext.current
    val latest by rememberUpdatedState(onBack)
    DisposableEffect(enabled) {
        val manager = if (enabled) context.getSystemService(ConnectivityManager::class.java) else null
        if (manager == null) return@DisposableEffect onDispose {}
        val main = Handler(Looper.getMainLooper())
        val offline = AtomicBoolean(!ConnectivityObserver.isOnline(context))
        val callback = object : ConnectivityManager.NetworkCallback() {
            override fun onLost(network: Network) {
                offline.set(true)
            }

            override fun onAvailable(network: Network) {
                if (offline.compareAndSet(true, false)) {
                    val _ = main.post { latest() }
                }
            }
        }
        val registered = attempt { manager.registerDefaultNetworkCallback(callback) }.isSuccess
        onDispose {
            if (registered) {
                val _ = attempt { manager.unregisterNetworkCallback(callback) }
            }
        }
    }
}

@Composable
internal fun SetupError(text: String) {
    Text(
        text,
        color = MaterialTheme.colorScheme.error,
        style = MaterialTheme.typography.bodyMedium,
        modifier = Modifier.fillMaxWidth().semantics { liveRegion = LiveRegionMode.Polite },
    )
}

data class CopyState(val loading: Boolean = false, val error: String? = null)

data class PreviewState(val loading: Boolean = false, val error: String? = null, val preview: SetupPreviewDto? = null)

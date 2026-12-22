package com.fieldrepository.app.workshopsetup.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.fieldrepository.app.analytics.ScreenAction
import com.fieldrepository.app.analytics.trackAction
import com.fieldrepository.app.data.LocationRequest
import com.fieldrepository.app.data.attempt
import com.fieldrepository.app.data.userMessage
import com.fieldrepository.app.ui.ActionRow
import com.fieldrepository.app.ui.Text
import com.fieldrepository.app.workshopsetup.data.SetupPersonDto
import com.fieldrepository.app.workshopsetup.data.SetupPreviewDto
import com.fieldrepository.app.workshopsetup.data.SetupResultDto
import com.fieldrepository.app.workshopsetup.data.SetupSourcesDto
import com.fieldrepository.app.workshopsetup.data.SetupStep
import com.fieldrepository.app.workshopsetup.data.WorkshopSetupApi
import com.fieldrepository.app.workshopsetup.data.WorkshopSetupDraft
import com.fieldrepository.app.workshopsetup.data.WorkshopSetupRules
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.serialization.json.Json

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

object WorkshopSetupCopy {
    const val TITLE = "Set up a field visit"
    const val SUMMARY = "The workshop, its questionnaire, team and announcement in one go."
    const val BACK = "Back"
    const val NEXT = "Next"
    const val SUBMIT = "Set up the visit"
    const val SUBMITTING = "Setting up…"
    const val SOURCES_FAILED = "Couldn't load workshops and questionnaires."
    const val SUBMIT_FAILED = "Couldn't set up the visit. Try again."
    const val COPY_FAILED = "Couldn't copy that team."
    const val PREVIEW_FAILED = "Couldn't prepare the preview."

    fun stepLine(index: Int, total: Int, label: String): String = "Step ${index + 1} of $total · $label"
}

@Composable
fun WorkshopSetupScreen(
    api: WorkshopSetupApi,
    selfId: String?,
    placeStep: @Composable (location: LocationRequest?, onChange: (LocationRequest?) -> Unit, showError: Boolean) -> Unit,
    onOpenWorkshop: (String) -> Unit,
    unsavedGuard: @Composable (dirty: Boolean, save: () -> Unit) -> Unit,
) {
    val scope = rememberCoroutineScope()
    val steps = SetupStep.entries
    var draft by rememberSaveable(stateSaver = DraftSaver) { mutableStateOf(WorkshopSetupRules.newDraft()) }
    var stepIndex by rememberSaveable { mutableIntStateOf(0) }
    var dirty by rememberSaveable { mutableStateOf(false) }
    var result by rememberSaveable(stateSaver = ResultSaver) { mutableStateOf<SetupResultDto?>(null) }
    var directorySearch by rememberSaveable { mutableStateOf("") }
    var problem by remember { mutableStateOf<String?>(null) }
    var showErrors by remember { mutableStateOf(false) }
    var submitting by remember { mutableStateOf(false) }
    var sources by remember { mutableStateOf<SetupSourcesDto?>(null) }
    var sourcesError by remember { mutableStateOf<String?>(null) }
    var directory by remember { mutableStateOf<List<SetupPersonDto>?>(null) }
    var copy by remember { mutableStateOf(CopyState()) }
    var preview by remember { mutableStateOf(PreviewState()) }
    var copyGeneration by remember { mutableIntStateOf(0) }

    LaunchedEffect(Unit) {
        attempt { api.sources(null) }
            .onSuccess { sources = it }
            .onFailure { sourcesError = it.userMessage(WorkshopSetupCopy.SOURCES_FAILED) }
    }

    LaunchedEffect(directorySearch) {
        if (directorySearch.isNotEmpty()) delay(SEARCH_DELAY_MS)
        attempt { api.directory(directorySearch.trim().ifEmpty { null }) }
            .onSuccess { directory = it }
            .onFailure { directory = emptyList() }
    }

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
        submitting = true
        problem = null
        scope.launch {
            attempt { api.setUp(body) }
                .onSuccess { answer ->
                    result = answer
                    dirty = false
                    if (answer.announced > 0) trackAction(ScreenAction.SHARE)
                }
                .onFailure { problem = it.userMessage(WorkshopSetupCopy.SUBMIT_FAILED) }
            submitting = false
        }
    }

    fun startAgain() {
        draft = WorkshopSetupRules.newDraft()
        result = null
        stepIndex = 0
        dirty = false
        problem = null
        showErrors = false
        copy = CopyState()
        preview = PreviewState()
    }

    unsavedGuard(dirty && result == null) { submit() }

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
        SetupStepper(steps = steps, current = stepIndex)
        sourcesError?.let { SetupError(it) }
        ElevatedCard(
            colors = CardDefaults.elevatedCardColors(containerColor = MaterialTheme.colorScheme.surface),
            shape = RoundedCornerShape(16.dp),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(modifier = Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                Text(steps[stepIndex].label, display = true, style = MaterialTheme.typography.titleLarge, color = MaterialTheme.colorScheme.onSurface)
                when (steps[stepIndex]) {
                    SetupStep.VISIT -> SetupVisitStep(draft = draft, showErrors = showErrors, onChange = ::update)
                    SetupStep.PLACE -> placeStep(draft.location, { update(draft.copy(location = it)) }, showErrors)
                    SetupStep.CRAFTS -> SetupCraftsStep(draft = draft, crafts = sources?.crafts.orEmpty(), onChange = ::update)
                    SetupStep.QUESTIONNAIRE -> SetupQuestionnaireStep(
                        draft = draft,
                        questionnaires = sources?.questionnaires,
                        onChange = ::update,
                    )
                    SetupStep.TEAM -> SetupTeamStep(
                        draft = draft,
                        selfId = selfId,
                        workshops = sources?.workshops,
                        workshopsTotal = sources?.workshopsTotal ?: 0,
                        directory = directory,
                        directorySearch = directorySearch,
                        copy = copy,
                        onCopyFrom = ::copyFrom,
                        onDirectorySearch = { directorySearch = it },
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

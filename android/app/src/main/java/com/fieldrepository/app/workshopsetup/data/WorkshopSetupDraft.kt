package com.fieldrepository.app.workshopsetup.data

import androidx.compose.runtime.Immutable
import com.fieldrepository.app.data.LocationRequest
import com.fieldrepository.app.ui.StatedPlace
import kotlinx.serialization.Serializable
import java.time.LocalDate
import java.util.UUID

enum class SetupStep(val label: String) {
    VISIT("Visit"),
    PLACE("Place"),
    CRAFTS("Crafts"),
    QUESTIONNAIRE("Questionnaire"),
    TEAM("Team"),
    INTERVIEWEE("Interviewee"),
    ANNOUNCE("Announce"),
}

enum class QuestionnaireMode(val label: String) {
    COPY("Copy one"),
    BUILD("Build one"),
    NONE("None"),
}

@Immutable
@Serializable
data class SetupTeamMember(
    val userId: String,
    val name: String? = null,
    val email: String? = null,
    val accessLevel: String = WorkshopSetupRules.DEFAULT_LEVEL,
    val copiedLevel: String? = null,
)

@Immutable
@Serializable
data class SetupQuestionDraft(val prompt: String = "", val isRequired: Boolean = false)

@Immutable
@Serializable
data class SetupSectionDraft(
    val title: String = "",
    val questions: List<SetupQuestionDraft> = listOf(SetupQuestionDraft()),
)

@Immutable
@Serializable
data class WorkshopSetupDraft(
    val clientKey: String,
    val title: String = "",
    val venue: String = "",
    val startDate: String = "",
    val endDate: String = "",
    val location: LocationRequest? = null,
    val statedPlace: StatedPlace = StatedPlace(),
    val craftIds: List<String> = emptyList(),
    val questionnaireMode: QuestionnaireMode = QuestionnaireMode.COPY,
    val cloneFromId: String = "",
    val cloneTitle: String = "",
    val buildTitle: String = "",
    val sections: List<SetupSectionDraft> = listOf(SetupSectionDraft()),
    val copyFromWorkshopId: String = "",
    val copiedRemoved: Boolean = false,
    val team: List<SetupTeamMember> = emptyList(),
    val placeholderOn: Boolean = false,
    val placeholderName: String = "",
    val placeholderCraftId: String = "",
    val announceOn: Boolean = true,
    val recipients: List<String> = emptyList(),
    val recipientsTouched: Boolean = false,
    val message: String = "",
)

object WorkshopSetupRules {
    const val DEFAULT_LEVEL = "CONTRIBUTE"
    val ACCESS_LEVELS: List<String> = listOf("VIEW", "CONTRIBUTE", "EDIT")
    const val SECTIONS_MAX = 60
    const val QUESTIONS_MAX = 120
    const val MESSAGE_MAX = 2000
    const val TITLE_MAX = 220
    const val VENUE_MAX = 180
    const val QUESTIONNAIRE_TITLE_MAX = 200
    const val SECTION_TITLE_MAX = 200
    const val QUESTION_MAX = 4000
    const val PLACEHOLDER_NAME_MAX = 120
    const val DIRECTORY_CEILING = 500

    fun levelLabel(level: String): String = when (level) {
        "VIEW" -> "View"
        "CONTRIBUTE" -> "Contribute"
        "EDIT" -> "Edit"
        else -> level
    }

    fun newClientKey(): String = "android-setup-${UUID.randomUUID()}"

    fun newDraft(today: LocalDate = LocalDate.now()): WorkshopSetupDraft =
        WorkshopSetupDraft(clientKey = newClientKey(), startDate = today.toString(), endDate = today.toString())

    fun memberName(name: String?, email: String?): String =
        name?.trim()?.takeIf { it.isNotEmpty() } ?: email?.trim()?.takeIf { it.isNotEmpty() } ?: "Unknown user"

    fun personLabel(name: String?, email: String?): String {
        val shownName = name?.trim().orEmpty()
        val shownEmail = email?.trim().orEmpty()
        return if (shownName.isNotEmpty() && shownEmail.isNotEmpty()) "$shownName · $shownEmail" else memberName(name, email)
    }

    fun withCopiedTeam(team: List<SetupTeamMember>, copied: List<SetupRosterPersonDto>): List<SetupTeamMember> {
        val added = team.filter { it.copiedLevel == null }
        val addedIds = added.map { it.userId }.toSet()
        val fromSource = copied.filter { it.userId !in addedIds }.map {
            SetupTeamMember(it.userId, it.name, it.email, it.accessLevel, copiedLevel = it.accessLevel)
        }
        return fromSource + added
    }

    fun withoutCopiedTeam(team: List<SetupTeamMember>): List<SetupTeamMember> = team.filter { it.copiedLevel == null }

    fun teamRecipients(team: List<SetupTeamMember>, selfId: String?): List<String> =
        team.map { it.userId }.filter { it != selfId }

    fun withTeam(draft: WorkshopSetupDraft, next: List<SetupTeamMember>, selfId: String?, anyone: Boolean): WorkshopSetupDraft {
        val members = next.map { it.userId }.toSet()
        val recipients = when {
            !draft.recipientsTouched -> teamRecipients(next, selfId)
            anyone -> draft.recipients
            else -> draft.recipients.filter { it in members }
        }
        return draft.copy(team = next, recipients = recipients)
    }

    fun <T> mergedById(base: List<T>, extra: List<T>, id: (T) -> String): List<T> {
        if (extra.isEmpty()) return base
        val seen = base.map(id).toSet()
        return base + extra.filter { id(it) !in seen }
    }

    fun questionnaireOf(draft: WorkshopSetupDraft): SetupQuestionnaireBody? = when {
        draft.questionnaireMode == QuestionnaireMode.COPY && draft.cloneFromId.isNotEmpty() ->
            SetupQuestionnaireBody(cloneFromId = draft.cloneFromId, title = draft.cloneTitle.trim().ifEmpty { null })
        draft.questionnaireMode == QuestionnaireMode.BUILD -> SetupQuestionnaireBody(
            build = SetupBuildBody(
                title = draft.buildTitle.trim(),
                sections = draft.sections.map { section ->
                    SetupSectionBody(
                        title = section.title.trim(),
                        questions = section.questions.map { SetupQuestionBody(it.prompt.trim(), it.isRequired) },
                    )
                },
            ),
        )
        else -> null
    }

    fun rosterOf(draft: WorkshopSetupDraft): SetupRosterBody {
        val copying = draft.copyFromWorkshopId.isNotEmpty() && !draft.copiedRemoved
        val add = draft.team
            .filter { !copying || it.copiedLevel == null || it.copiedLevel != it.accessLevel }
            .map { SetupGrantBody(it.userId, it.accessLevel) }
        return SetupRosterBody(copyFromWorkshopId = if (copying) draft.copyFromWorkshopId else null, add = add)
    }

    fun problem(step: SetupStep, draft: WorkshopSetupDraft): String? = when (step) {
        SetupStep.VISIT -> when {
            draft.title.isBlank() -> "Enter a title."
            draft.venue.isBlank() -> "Enter the venue."
            dayOf(draft.startDate) == null -> "Choose the dates."
            endsBeforeStart(draft) -> "The visit ends before it starts. Check the dates."
            else -> null
        }
        SetupStep.PLACE -> when {
            draft.location == null -> "Drop a pin on the map."
            draft.location?.state.isNullOrBlank() || draft.location?.district.isNullOrBlank() -> "Choose the state and district."
            else -> null
        }
        SetupStep.CRAFTS -> null
        SetupStep.QUESTIONNAIRE -> questionnaireProblem(draft)
        SetupStep.TEAM -> null
        SetupStep.INTERVIEWEE -> if (draft.placeholderOn && draft.placeholderName.isBlank()) "Enter the interviewee's name." else null
        SetupStep.ANNOUNCE -> when {
            !draft.announceOn -> null
            draft.recipients.isEmpty() -> "Choose who gets the announcement."
            draft.message.length > MESSAGE_MAX -> "Keep the message under $MESSAGE_MAX characters."
            else -> null
        }
    }

    private fun questionnaireProblem(draft: WorkshopSetupDraft): String? = when (draft.questionnaireMode) {
        QuestionnaireMode.COPY -> if (draft.cloneFromId.isEmpty()) "Choose a questionnaire to copy." else null
        QuestionnaireMode.BUILD -> when {
            draft.buildTitle.isBlank() -> "Give the questionnaire a title."
            draft.sections.any { it.title.isBlank() } -> "Give every section a title."
            draft.sections.any { it.questions.isEmpty() } -> "Add a question to every section."
            draft.sections.any { section -> section.questions.any { it.prompt.isBlank() } } -> "Fill in every question."
            else -> null
        }
        QuestionnaireMode.NONE -> null
    }

    private fun endsBeforeStart(draft: WorkshopSetupDraft): Boolean {
        val start = dayOf(draft.startDate) ?: return false
        val end = dayOf(draft.endDate) ?: return false
        return end.isBefore(start)
    }

    fun firstProblem(draft: WorkshopSetupDraft): Pair<SetupStep, String>? =
        SetupStep.entries.firstNotNullOfOrNull { step -> problem(step, draft)?.let { step to it } }

    fun dayOf(text: String): LocalDate? = text.trim().takeIf { it.length >= 10 }?.let {
        try {
            LocalDate.parse(it.take(10))
        } catch (malformed: java.time.format.DateTimeParseException) {
            null
        }
    }

    fun startOfDay(text: String): String? = dayOf(text)?.let { "${it}T00:00:00.000Z" }

    fun endOfDay(text: String): String? = dayOf(text)?.let { "${it}T23:59:59.999Z" }

    fun body(draft: WorkshopSetupDraft): WorkshopSetupBody? {
        val location = draft.location ?: return null
        val start = startOfDay(draft.startDate) ?: return null
        val message = draft.message.trim()
        return WorkshopSetupBody(
            clientKey = draft.clientKey,
            title = draft.title.trim(),
            startDate = start,
            endDate = endOfDay(draft.endDate.ifBlank { draft.startDate }),
            place = draft.venue.trim(),
            location = location,
            craftIds = draft.craftIds,
            questionnaire = questionnaireOf(draft),
            roster = rosterOf(draft),
            placeholder = if (draft.placeholderOn) {
                SetupPlaceholderBody(draft.placeholderName.trim(), draft.placeholderCraftId.ifEmpty { null })
            } else {
                null
            },
            announce = if (draft.announceOn && draft.recipients.isNotEmpty()) {
                SetupAnnounceBody(draft.recipients, message.ifEmpty { null })
            } else {
                null
            },
        )
    }

    fun previewBody(draft: WorkshopSetupDraft): SetupPreviewBody = SetupPreviewBody(
        title = draft.title.trim().ifEmpty { "Field visit" },
        startDate = startOfDay(draft.startDate),
        endDate = endOfDay(draft.endDate),
        place = draft.venue.trim().ifEmpty { null },
        message = draft.message.trim().ifEmpty { null },
    )
}

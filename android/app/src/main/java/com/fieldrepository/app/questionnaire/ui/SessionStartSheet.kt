package com.fieldrepository.app.questionnaire.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Link
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.InputChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SheetValue
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.changedToDownIgnoreConsumed
import androidx.compose.ui.input.pointer.changedToUpIgnoreConsumed
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTag as semanticsTag
import androidx.compose.ui.unit.dp
import com.fieldrepository.app.data.Naming
import com.fieldrepository.app.data.attempt
import com.fieldrepository.app.questionnaire.data.ConsentBasis
import com.fieldrepository.app.questionnaire.data.QArtisanOption
import com.fieldrepository.app.questionnaire.data.QArtisanRef
import com.fieldrepository.app.questionnaire.data.QFormOption
import com.fieldrepository.app.questionnaire.data.QResearcherRef
import com.fieldrepository.app.questionnaire.data.QRespondentInput
import com.fieldrepository.app.questionnaire.data.QSession
import com.fieldrepository.app.questionnaire.data.QSessionCreate
import com.fieldrepository.app.questionnaire.data.QSessionLocation
import com.fieldrepository.app.questionnaire.data.QSubjects
import com.fieldrepository.app.questionnaire.data.QWorkshopOption
import com.fieldrepository.app.questionnaire.data.QuestionnaireCopy
import com.fieldrepository.app.questionnaire.data.QuestionnaireKind
import com.fieldrepository.app.questionnaire.data.QuestionnaireV2
import com.fieldrepository.app.questionnaire.data.RecordBy
import com.fieldrepository.app.questionnaire.data.RespondentKind
import com.fieldrepository.app.questionnaire.data.SessionOutbox
import com.fieldrepository.app.questionnaire.data.SessionPurpose
import com.fieldrepository.app.questionnaire.data.SharedLanguages
import com.fieldrepository.app.questionnaire.data.SubjectRole
import com.fieldrepository.app.questionnaire.portal.QuestionnairePortal
import com.fieldrepository.app.ui.ActionRow
import com.fieldrepository.app.ui.CalendarField
import com.fieldrepository.app.ui.LocalInputInert
import com.fieldrepository.app.ui.SearchableMultiSelectField
import com.fieldrepository.app.ui.SearchableSelectField
import com.fieldrepository.app.ui.SelectOption
import com.fieldrepository.app.ui.StatedPlace
import com.fieldrepository.app.ui.field
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.Serializable
import java.time.Instant
import java.time.LocalDate

private const val START_SAVE_DELAY_MS = 400L

internal val SESSION_LANGUAGES: List<SelectOption> = SharedLanguages.labels.map { (code, label) -> SelectOption(code, label) }

@Serializable
data class StartGuest(val localId: String, val name: String, val kind: String = RespondentKind.GUEST.wire, val notes: String = "") {
    fun input(): QRespondentInput = QRespondentInput(
        name = SessionOutbox.tidyName(name).ifBlank { null },
        kind = kind,
        notes = notes.trim().ifBlank { null }
    )
}

@Serializable
data class AddressMismatch(
    val workshopId: String,
    val state: String,
    val district: String,
    val theirState: String,
    val theirDistrict: String
) {
    val differs: Boolean get() = unlike(state, theirState) || unlike(district, theirDistrict)

    fun sentence(workshopTitle: String): String =
        QuestionnaireCopy.addressDiffers(line(district, state), workshopTitle.trim(), line(theirDistrict, theirState))

    companion object {
        fun between(here: StatedPlace, workshop: QWorkshopOption): AddressMismatch = AddressMismatch(
            workshopId = workshop.id,
            state = here.state.trim(), district = here.district.trim(),
            theirState = workshop.state?.trim().orEmpty(), theirDistrict = workshop.district?.trim().orEmpty()
        )
    }

    private fun unlike(mine: String, theirs: String): Boolean =
        mine.isNotEmpty() && theirs.isNotEmpty() && !mine.equals(theirs, ignoreCase = true)

    private fun line(vararg parts: String): String = parts.filter { it.isNotEmpty() }.joinToString(", ")
}

@Serializable
data class StartForm(
    val workshopId: String = "",
    val questionnaireId: String = "",
    @Serializable(with = DayAsText::class) val date: LocalDate? = LocalDate.now(Naming.IST),
    val group: Boolean = false,
    val artisanIds: List<String> = emptyList(),
    val guests: List<StartGuest> = emptyList(),
    val purpose: String = SessionPurpose.FIRST_SITTING.wire,
    val place: String = "",
    val location: QSessionLocation? = null,
    val languageCode: String = "",
    val languageOther: String = "",
    val note: String = "",
    val crafts: List<String> = emptyList(),
    val craftsByHand: List<String> = emptyList(),
    val recordBy: String = RecordBy.SECTION.wire,
    val statedPlace: StatedPlace = StatedPlace(),
    val placeFromWorkshop: String = "",
    val addressFromWorkshop: StatedPlace = StatedPlace(),
    val addressKept: AddressMismatch? = null,
    val placeByHand: Boolean = false,
    val addressSetBy: SetBy? = null,
    val pointSetBy: SetBy? = null
) {
    val canStart: Boolean get() = questionnaireId.isNotBlank() && date != null && (artisanIds.isNotEmpty() || guests.any { it.input().name != null || it.kind == RespondentKind.SELF.wire })

    val subjectIds: List<String> get() = artisanIds + guests.map { it.localId }

    private val address: StatedPlace get() = location?.stated() ?: statedPlace

    val whereByHand: Boolean get() =
        (!address.isEmpty && (addressSetBy ?: SetBy.HAND) == SetBy.HAND) || (location != null && (pointSetBy ?: SetBy.HAND) == SetBy.HAND)

    val measuredBesideWorkshopAddress: Boolean get() =
        addressSetBy == SetBy.WORKSHOP && !address.isEmpty && location != null && pointSetBy == SetBy.PHONE

    fun withWorkshop(w: QWorkshopOption?): StartForm {
        val theirs = w.address()
        val next = copy(workshopId = w?.id.orEmpty(), placeByHand = placeByHand && place.isNotBlank())
        if (whereByHand || placeHoldsAddress || (theirs.isEmpty && addressSetBy == SetBy.PHONE)) {
            val same = theirs.state == address.state && theirs.district == address.district
            return next.copy(
                addressFromWorkshop = if (same) theirs else StatedPlace(),
                addressSetBy = if (!same && addressSetBy == SetBy.WORKSHOP) SetBy.HAND else addressSetBy
            ).withTownOf(w)
        }
        return next.copy(
            location = location?.withAddress(theirs), statedPlace = theirs,
            addressFromWorkshop = theirs, addressSetBy = SetBy.WORKSHOP
        ).withTownOf(w)
    }

    private val placeIsOwn: Boolean get() = placeByHand || (place.isNotBlank() && place != placeFromWorkshop)

    private val placeHoldsAddress: Boolean get() =
        placeIsOwn && place.isNotBlank() && (address.state.isNotBlank() || address.district.isNotBlank())

    fun withTownOf(workshop: QWorkshopOption?): StartForm {
        val town = workshop?.place.orEmpty()
        return copy(place = if (placeIsOwn) place else if (elsewhereThan(workshop)) "" else town, placeFromWorkshop = town)
    }

    fun withWhere(where: SessionWhere, workshop: QWorkshopOption?): StartForm {
        val moved = where.location?.latitude != location?.latitude || where.location?.longitude != location?.longitude
        val next = copy(
            place = where.place, location = where.location, statedPlace = where.statedPlace,
            placeByHand = placeByHand || where.place != place,
            pointSetBy = if (where.location == null) null else if (moved) where.setBy else pointSetBy
        )
        val marked = when {
            next.address == address -> next
            where.setBy == SetBy.HAND || address.isEmpty -> next.copy(addressSetBy = where.setBy)
            else -> next
        }
        return if (workshop == null) marked else marked.withTownOf(workshop)
    }

    private fun elsewhereThan(workshop: QWorkshopOption?): Boolean = mismatchWith(workshop)?.differs == true || standsAlone(workshop)

    private fun standsAlone(workshop: QWorkshopOption?): Boolean = !workshop.address().isEmpty &&
        address.state.isBlank() && address.district.isBlank() && (address.village.isNotBlank() || address.pincode.isNotBlank())

    private fun mismatchWith(workshop: QWorkshopOption?): AddressMismatch? =
        workshop?.let { AddressMismatch.between(address, it) }

    fun addressMismatch(workshop: QWorkshopOption?): AddressMismatch? =
        mismatchWith(workshop)?.takeIf { it.differs && it != addressKept }

    fun withWorkshopAddress(workshop: QWorkshopOption): StartForm = copy(
        place = "", placeByHand = false,
        location = location?.takeIf { pointSetBy == SetBy.PHONE }?.withAddress(workshop.address()),
        pointSetBy = pointSetBy.takeIf { it == SetBy.PHONE },
        statedPlace = workshop.address(), addressFromWorkshop = workshop.address(), addressSetBy = SetBy.WORKSHOP,
        addressKept = null
    ).withTownOf(workshop)

    val missing: String? get() = when {
        questionnaireId.isBlank() -> "start.missingForm"
        date == null -> "start.missingDate"
        !canStart -> "start.missingArtisan"
        else -> null
    }

    fun placeToSave(workshop: QWorkshopOption?): String {
        val typed = (if (workshop == null) this else withTownOf(workshop)).place.trim()
        if (location != null) return if (typed.isEmpty() && elsewhereThan(workshop)) location.addressLine() else typed
        val theirState = (workshop?.state ?: addressFromWorkshop.state).trim()
        val theirDistrict = (workshop?.district ?: addressFromWorkshop.district).trim()
        val state = statedPlace.state.trim()
        val district = statedPlace.district.trim()
        val repeats = (state.isEmpty() || state.equals(theirState, ignoreCase = true)) &&
            (district.isEmpty() || district.equals(theirDistrict, ignoreCase = true))
        val chosen = listOf(statedPlace.village.trim()) +
            (if (repeats) emptyList() else listOf(district, state)) + statedPlace.pincode.trim()
        val named = typed.split(",").map { it.trim().lowercase() }.toMutableSet()
        val added = chosen.filter { it.isNotEmpty() && named.add(it.lowercase()) }
        return (listOf(typed) + added).filter { it.isNotEmpty() }.joinToString(", ")
    }

    fun startProblem(workshop: QWorkshopOption?): String? =
        missing ?: "session.addressTooLong".takeIf { placeToSave(workshop).length > SESSION_PLACE_MAX }

    fun titlePreview(workshop: QWorkshopOption?, artisans: Map<String, QArtisanOption>, meName: String?): String = Naming.sessionTitle(
        Naming.SessionFields(
            sessionDate = date,
            place = placeToSave(workshop).ifBlank { null },
            workshopDistrict = workshop?.district ?: workshop?.place,
            workshopCraft = workshop?.craft,
            participantCrafts = artisanIds.map { artisans[it]?.craft },
            participantNames = artisanIds.map { artisans[it]?.name.orEmpty() } +
                guests.map { g -> if (g.kind == RespondentKind.SELF.wire) meName.orEmpty() else g.name.trim() }
        )
    )

    fun toCreate(clientKey: String, me: String?, now: Instant, workshop: QWorkshopOption? = null): QSessionCreate = QSessionCreate(
        clientKey = clientKey,
        questionnaireId = questionnaireId,
        workshopId = workshopId.ifBlank { null }.takeUnless { QuestionnairePortal.FILES_UNDER_DESIGN_WORKSHOP },
        designWorkshopId = workshopId.ifBlank { null }.takeIf { QuestionnairePortal.FILES_UNDER_DESIGN_WORKSHOP },
        sessionDate = date!!.toString(),
        startedAt = now.toString(),
        purpose = purpose,
        place = placeToSave(workshop).ifBlank { null },
        languageCode = languageCode.ifBlank { null },
        languageOther = languageOther.ifBlank { null }?.takeIf { languageCode == "other" },
        note = note.trim().take(80).ifBlank { null },
        participants = artisanIds.map { QArtisanRef(it) },
        researchers = listOfNotNull(me?.let { QResearcherRef(it, "LEAD") }),
        respondents = guests.map { it.input() },
        location = location,
        crafts = crafts,
        craftsByHand = craftsByHand,
        recordBy = recordBy
    )
}

internal const val ARTISANS_ALL_RECORDS = "__all_records__"
internal const val ARTISAN_PAGE_SIZE = 100
internal const val ARTISAN_PAGES = 50
internal const val ARTISANS_WORKSHOP_ONLY = "__workshop_only__"

internal fun craftsFor(fromArtisans: List<String?>, byHand: List<String>): List<String> {
    val seen = linkedMapOf<String, String>()
    (fromArtisans + byHand).forEach { name ->
        val clean = name?.trim().orEmpty()
        if (clean.isNotEmpty()) seen.putIfAbsent(clean.lowercase(), clean)
    }
    return seen.values.toList()
}

internal fun scopeOption(workshopChosen: Boolean, showAll: Boolean): SelectOption? = when {
    !workshopChosen -> null
    showAll -> SelectOption(ARTISANS_WORKSHOP_ONLY, QuestionnaireCopy.s("start.workshopOnly"))
    else -> SelectOption(ARTISANS_ALL_RECORDS, QuestionnaireCopy.s("start.allRecords"))
}

internal fun startFormFor(resolved: String?, current: String, forms: List<QFormOption>): String = when {
    resolved != null && forms.any { it.id == resolved } -> resolved
    current.isNotBlank() && forms.any { it.id == current } -> current
    else -> forms.firstOrNull { it.isDefault }?.id ?: forms.firstOrNull()?.id.orEmpty()
}

internal fun recordByOptions(): List<SelectOption> = listOf(
    SelectOption(RecordBy.SECTION.wire, QuestionnaireCopy.t("recordBySection")),
    SelectOption(RecordBy.QUESTION.wire, QuestionnaireCopy.t("recordByQuestion"))
)

private fun QWorkshopOption?.address(): StatedPlace =
    StatedPlace(state = this?.state?.trim().orEmpty(), district = this?.district?.trim().orEmpty())

internal fun QSessionLocation.addressLine(): String =
    listOf(village, district, state).mapNotNull { it?.trim()?.ifBlank { null } }.joinToString(", ").take(SESSION_PLACE_MAX)

internal fun QSessionLocation.withAddress(address: StatedPlace): QSessionLocation = copy(
    state = address.state.ifBlank { null },
    district = address.district.ifBlank { null },
    village = address.village.ifBlank { null },
    pincode = address.pincode.ifBlank { null },
    subjectLatitude = address.pinLat.toDoubleOrNull(),
    subjectLongitude = address.pinLng.toDoubleOrNull()
)

internal fun placeFromWorkshop(form: StartForm, workshop: QWorkshopOption?): Boolean {
    val auto = workshop?.place?.trim().orEmpty()
    return auto.isNotEmpty() && !form.placeByHand && form.place.trim() == auto
}

internal fun formFromWorkshop(form: StartForm, resolved: String?, touched: Boolean): Boolean =
    !touched && form.workshopId.isNotBlank() && resolved != null && resolved == form.questionnaireId

internal fun Modifier.inertWhile(inert: Boolean): Modifier = if (!inert) this else pointerInput(Unit) {
    awaitPointerEventScope {
        while (true) awaitPointerEvent(PointerEventPass.Initial).changes.forEach { if (it.changedToDownIgnoreConsumed() || it.changedToUpIgnoreConsumed()) it.consume() }
    }
}

internal fun craftsRecordOwner(form: StartForm, crafts: Map<String, String?>, names: Map<String, String>): String? {
    if (form.crafts.isEmpty() || form.craftsByHand.isNotEmpty()) return null
    val owners = form.artisanIds.filter { !crafts[it].isNullOrBlank() }
    if (owners.isEmpty() || craftsFor(owners.map { crafts[it] }, emptyList()) != form.crafts) return null
    val shown = owners.mapNotNull { names[it]?.trim()?.ifBlank { null } }.distinct()
    return when (shown.size) {
        0 -> null
        1 -> shown[0]
        else -> shown.dropLast(1).joinToString(", ") + " and " + shown.last()
    }
}

@Composable
internal fun ProvenanceTag(text: String, modifier: Modifier = Modifier) {
    Row(
        modifier.padding(start = 4.dp).testTag("q-provenance"),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(Icons.Filled.Link, contentDescription = null, tint = MaterialTheme.field.muted, modifier = Modifier.size(14.dp))
        Text(text, color = MaterialTheme.field.muted, style = MaterialTheme.typography.bodySmall)
    }
}

@Composable
internal fun AddressMismatchNotice(sentence: String?, onTake: () -> Unit, onKeep: () -> Unit) {
    Box(Modifier.fillMaxWidth().semantics { liveRegion = LiveRegionMode.Polite }) {
        if (sentence != null) Surface(
            color = MaterialTheme.field.warningContainer, shape = MaterialTheme.shapes.medium,
            modifier = Modifier.fillMaxWidth().padding(top = 8.dp).testTag("q-address-differs")
        ) {
            Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(sentence, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.field.onWarningContainer)
                ActionRow(Modifier.fillMaxWidth()) {
                    OutlinedButton(onClick = onTake, modifier = Modifier.testTag("q-address-take")) { Text(QuestionnaireCopy.s("start.addressTake")) }
                    OutlinedButton(onClick = onKeep, modifier = Modifier.testTag("q-address-keep")) { Text(QuestionnaireCopy.s("start.addressKeep")) }
                }
            }
        }
    }
}

internal fun formOptions(forms: List<QFormOption>, bound: Set<String>): List<SelectOption> =
    forms.sortedWith(compareBy<QFormOption> { kindOrder(it.kind) }.thenBy { it.id !in bound }.thenBy { it.title.lowercase() }).map { f ->
        SelectOption(f.id, f.title, listOfNotNull(f.kindLabel.ifBlank { null }, QuestionnaireCopy.s("form.bound").takeIf { f.id in bound }).joinToString(" · ").ifBlank { null })
    }

private fun kindOrder(kind: String?): Int = QuestionnaireKind.entries.indexOfFirst { it.wire == kind }.let { if (it < 0) Int.MAX_VALUE else it }

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun SessionStartSheet(
    v2: QuestionnaireV2,
    workshops: List<QWorkshopOption>,
    forms: List<QFormOption>,
    artisans: List<QArtisanOption>,
    meId: String?,
    meName: String? = null,
    prefillArtisanIds: List<String> = emptyList(),
    prefillFormId: String? = null,
    defaultWorkshopId: String? = null,
    consentOf: suspend (String) -> String? = { v2.consentState(it) },
    onDismiss: () -> Unit,
    onStarted: (clientKey: String) -> Unit,
    onJoined: (session: QSession) -> Unit,
    onError: (String) -> Unit
) {
    val scope = rememberCoroutineScope()
    var registered by remember { mutableStateOf<List<Pair<String, NewArtisan>>>(emptyList()) }
    var showAll by remember { mutableStateOf(false) }
    var scoped by remember { mutableStateOf<List<QArtisanOption>?>(null) }
    var scopedLoading by remember { mutableStateOf(true) }
    var resolving by remember { mutableStateOf(true) }
    var craftCatalog by remember { mutableStateOf<List<String>>(emptyList()) }
    var registering by remember { mutableStateOf(false) }
    var addingGuest by remember { mutableStateOf(false) }
    val byId = remember(artisans, registered, scoped) {
        artisans.associateBy { it.id } + scoped.orEmpty().associateBy { it.id } +
            registered.associate { (id, a) -> id to QArtisanOption(id = id, name = a.name.trim(), place = a.place.trim(), craft = a.craftName.trim().ifBlank { null }) }
    }
    fun freshForm() = StartForm(
        questionnaireId = startFormFor(prefillFormId, "", forms),
        artisanIds = prefillArtisanIds, group = prefillArtisanIds.size > 1
    )
    var form by remember { mutableStateOf(freshForm()) }
    val stored = remember { meId?.let { StartDraftFile(v2.filesDir, it, prefillArtisanIds, prefillFormId) } }
    var restored by remember { mutableStateOf(false) }
    var round by remember { mutableIntStateOf(0) }
    var bound by remember { mutableStateOf(emptySet<String>()) }
    var resolvedForm by remember { mutableStateOf<String?>(null) }
    val consent = remember { mutableStateMapOf<String, String?>() }
    var openMatch by remember { mutableStateOf<QSession?>(null) }
    var starting by remember { mutableStateOf(false) }
    val workshop = workshops.firstOrNull { it.id == form.workshopId }
    var workshopTouched by remember { mutableStateOf(false) }
    var formTouched by remember { mutableStateOf(prefillFormId != null) }

    LaunchedEffect(workshops, defaultWorkshopId) {
        if (workshopTouched || form.workshopId.isNotBlank()) return@LaunchedEffect
        mostRecentRecordableWorkshop(workshops, defaultWorkshopId)?.let { form = form.withWorkshop(it) }
    }
    LaunchedEffect(stored) {
        val file = stored ?: return@LaunchedEffect
        file.load()?.let { kept ->
            form = kept.reopened(Instant.now())
            workshopTouched = true
            formTouched = formTouched || kept.formChosen
            restored = true
            round++
        }
        snapshotFlow { Triple(form, registered, formTouched) }.collectLatest { (now, own, chosen) ->
            delay(START_SAVE_DELAY_MS)
            val ownIds = own.map { it.first }
            val keep = now.copy(artisanIds = now.artisanIds.filterNot { it in ownIds })
            val place = workshops.firstOrNull { it.id == now.workshopId }?.place
            if (restored || now.begun(prefillArtisanIds, LocalDate.now(Naming.IST), place)) {
                file.save(StoredStart(Instant.now().toString(), keep, chosen))
            }
        }
    }
    LaunchedEffect(workshop, round) {
        if (workshop != null) form = form.withTownOf(workshop)
    }
    LaunchedEffect(form.workshopId) {
        resolving = true
        val resolution = withTimeoutOrNull(4_000) {
            attempt {
                if (QuestionnairePortal.FILES_UNDER_DESIGN_WORKSHOP) v2.api.formFor(designWorkshopId = form.workshopId.ifBlank { null })
                else v2.api.formFor(workshopId = form.workshopId.ifBlank { null })
            }.getOrNull()
        }
        bound = resolution?.bound?.map { it.questionnaireId }?.toSet().orEmpty()
        resolvedForm = resolution?.questionnaireId
        if (!formTouched) form = form.copy(questionnaireId = startFormFor(resolution?.questionnaireId, form.questionnaireId, forms))
        resolving = false
    }

    LaunchedEffect(Unit) {
        val names = withContext(Dispatchers.IO) { attempt { v2.api.crafts().items.mapNotNull { (it.name ?: it.title)?.trim()?.ifBlank { null } } }.getOrDefault(emptyList()) }
        craftCatalog = names
        val _ = attempt { QuestionnairePortal.refreshCrafts(v2.appContext) }
    }
    LaunchedEffect(form.workshopId, showAll) {
        scopedLoading = true
        val id = form.workshopId.ifBlank { null }
        val key = if (QuestionnairePortal.FILES_UNDER_DESIGN_WORKSHOP) "designWorkshopId" else "workshopId"
        val fetched = if (id == null) null else withContext(Dispatchers.IO) { attempt {
            val scope = if (showAll) emptyMap() else mapOf(key to id)
            val found = mutableListOf<QArtisanOption>()
            for (page in 1..ARTISAN_PAGES) {
                val items = v2.api.artisansIn(scope, page = page).items
                found += items.map { it.option() }
                if (items.size < ARTISAN_PAGE_SIZE) break
            }
            found.distinctBy { it.id }
        }.getOrNull() }
        scoped = fetched
        scopedLoading = false
    }
    val autoCrafts = form.artisanIds.mapNotNull { byId[it]?.craft }
    LaunchedEffect(autoCrafts) {
        val next = craftsFor(autoCrafts, form.craftsByHand)
        if (next != form.crafts) form = form.copy(crafts = next)
    }

    LaunchedEffect(form.artisanIds) {
        form.artisanIds.filter { id -> registered.none { it.first == id } }.forEach { id -> if (!consent.containsKey(id)) consent[id] = consentOf(id) }
    }

    val consentLoading = form.artisanIds.any { id -> registered.none { it.first == id } && !consent.containsKey(id) }
    val artisansPending = scopedLoading && form.artisanIds.any { it !in byId }
    val coverage = coverageLine(v2, form, byId, forms.firstOrNull { it.id == form.questionnaireId }?.sectionCount)
    val coveragePending = coverage == null && form.artisanIds.isNotEmpty() && (resolving || artisansPending)
    val slotsLoading = consentLoading || coveragePending || artisansPending
    var settled by remember { mutableStateOf(false) }
    LaunchedEffect(slotsLoading) {
        if (slotsLoading) settled = false
        else {
            withFrameNanos { }
            settled = true
        }
    }
    val settling = slotsLoading || !settled
    val inert by rememberUpdatedState(settling)

    fun dismiss() {
        stored?.clear(last = true)
        onDismiss()
    }

    val sheet = rememberBottomSheetState(initialValue = SheetValue.Hidden, enabledValues = setOf(SheetValue.Hidden, SheetValue.Expanded))
    var leaving by remember { mutableStateOf(false) }

    fun leave() {
        if (restored || registered.isNotEmpty() || form.begun(prefillArtisanIds, LocalDate.now(Naming.IST), workshop?.place)) leaving = true else dismiss()
    }

    fun keepDraft() {
        val ownIds = registered.map { it.first }
        stored?.save(StoredStart(Instant.now().toString(), form.copy(artisanIds = form.artisanIds.filterNot { it in ownIds }), formTouched))
        onDismiss()
    }

    fun startOver() {
        stored?.clear()
        restored = false
        registered = emptyList()
        formTouched = prefillFormId != null
        workshopTouched = false
        val fresh = freshForm()
        form = mostRecentRecordableWorkshop(workshops, defaultWorkshopId)?.let { fresh.withWorkshop(it) } ?: fresh
        round++
    }

    fun create() {
        val key = SessionOutbox.newKey()
        scope.launch {
            val locals = registered.filter { (id, _) -> id in form.artisanIds }.map { (id, a) ->
                id to QuestionnairePortal.artisanCreateJson(a, form.workshopId)
            }
            attempt {
                v2.outbox.startSession(form.toCreate(key, meId, Instant.now(), workshop), meId, localArtisans = locals, guestIds = form.guests.map { it.localId })
            }
                .onSuccess {
                    registered.filter { (id, _) -> id in form.artisanIds }.forEach { (id, a) -> v2.rememberLocalArtisan(id, a.name.trim()) }
                    stored?.clear(last = true)
                    v2.requestSync(); onStarted(key)
                }
                .onFailure { onError(QuestionnaireCopy.s("error.startSession")) }
            starting = false
        }
    }

    ModalBottomSheet(onDismissRequest = ::leave, sheetState = sheet) {
        Column(
            Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp).padding(bottom = 16.dp).navigationBarsPadding(),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Text(QuestionnaireCopy.s("sessions.new"), style = MaterialTheme.typography.titleLarge)
            if (restored) Row(Modifier.fillMaxWidth().testTag("q-start-restored"), verticalAlignment = Alignment.CenterVertically) {
                Text(QuestionnaireCopy.s("start.restored"), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.field.body, modifier = Modifier.weight(1f))
                TextButton(onClick = ::startOver) { Text(QuestionnaireCopy.s("start.over")) }
            }
            SearchableSelectField(
                label = QuestionnaireCopy.s("start.workshop"),
                options = listOf(SelectOption("", QuestionnaireCopy.s("start.fieldVisit"))) + workshops.map { SelectOption(it.id, it.title, it.place) },
                selectedValue = form.workshopId,
                includeNone = false,
                searchable = true
            ) { id ->
                workshopTouched = true
                form = form.withWorkshop(workshops.firstOrNull { it.id == id })
            }
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                SearchableSelectField(
                    label = QuestionnaireCopy.s("start.instrument"),
                    options = formOptions(forms, bound),
                    selectedValue = form.questionnaireId,
                    includeNone = false,
                    searchable = true
                ) { formTouched = true; form = form.copy(questionnaireId = it) }
                if (formFromWorkshop(form, resolvedForm, formTouched)) ProvenanceTag(QuestionnaireCopy.t("fromThisWorkshop"))
            }
            CalendarField(label = QuestionnaireCopy.s("start.date"), value = form.date, onValueChange = { form = form.copy(date = it) }, clearable = false)
            SegmentedChoice(
                label = QuestionnaireCopy.s("start.mode"),
                options = listOf(SelectOption("I", QuestionnaireCopy.s("start.mode.individual")), SelectOption("G", QuestionnaireCopy.s("start.mode.group"))),
                selectedValue = if (form.group) "G" else "I"
            ) { v -> form = form.copy(group = v == "G", artisanIds = if (v == "I") form.artisanIds.take(1) else form.artisanIds, guests = if (v == "I" && form.artisanIds.isNotEmpty()) emptyList() else form.guests) }
            val listed = scoped?.let { fetched -> fetched + artisans.filter { a -> (showAll || a.id in form.artisanIds) && fetched.none { it.id == a.id } } } ?: artisans
            val artisanOptions = listOfNotNull(scopeOption(form.workshopId.isNotBlank(), showAll)) +
                listed.map { SelectOption(it.id, it.name, it.place.ifBlank { null }) } +
                registered.map { (id, a) -> SelectOption(id, a.name.trim(), QuestionnaireCopy.s("artisan.onPhone")) }
            fun scopeChosen(ids: Collection<String>): Boolean {
                if (ARTISANS_ALL_RECORDS in ids) { showAll = true; return true }
                if (ARTISANS_WORKSHOP_ONLY in ids) { showAll = false; return true }
                return false
            }
            if (form.group) {
                SearchableMultiSelectField(
                    label = QuestionnaireCopy.s("start.artisans"),
                    options = artisanOptions,
                    selected = form.artisanIds.toSet()
                ) { picked ->
                    scopeChosen(picked)
                    val chosen = picked - ARTISANS_ALL_RECORDS - ARTISANS_WORKSHOP_ONLY
                    form = form.copy(artisanIds = form.artisanIds.filter { it in chosen } + chosen.filter { it !in form.artisanIds })
                }
            } else {
                SearchableSelectField(
                    label = QuestionnaireCopy.s("start.artisan"),
                    options = artisanOptions,
                    selectedValue = form.artisanIds.firstOrNull().orEmpty(),
                    includeNone = false,
                    searchable = true
                ) { if (!scopeChosen(listOf(it))) form = form.copy(artisanIds = listOf(it), guests = emptyList()) }
            }
            if (form.guests.isNotEmpty()) FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                form.guests.forEach { g ->
                    InputChip(
                        selected = true,
                        onClick = { form = form.copy(guests = form.guests - g) },
                        label = { Text(if (g.kind == RespondentKind.SELF.wire) QuestionnaireCopy.s("guest.myself") else g.name.trim()) }
                    )
                }
            }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                TextButton(onClick = { registering = true }) { Text(QuestionnaireCopy.s("artisan.new")) }
                TextButton(onClick = { addingGuest = true }) { Text(QuestionnaireCopy.s("guest.someoneElse")) }
                if (form.guests.none { it.kind == RespondentKind.SELF.wire }) TextButton(onClick = {
                    val me = StartGuest(QSubjects.newLocalGuest(), meName.orEmpty(), RespondentKind.SELF.wire)
                    form = if (form.group) form.copy(guests = form.guests + me) else form.copy(artisanIds = emptyList(), guests = listOf(me))
                }) { Text(QuestionnaireCopy.s("guest.myself")) }
            }
            if (coverage != null) Text(coverage, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.field.muted)
            else if (coveragePending) {
                Text(" ", style = MaterialTheme.typography.bodySmall, modifier = Modifier.clearAndSetSemantics { semanticsTag = "q-coverage-pending" })
            }
            Column(
                Modifier.fillMaxWidth().inertWhile(settling).testTag(if (settling) "q-start-settling" else "q-start-settled"),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                CompositionLocalProvider(LocalInputInert provides settling) {
                    form.artisanIds.filter { id ->
                        if (consent.containsKey(id)) consent[id] in setOf(null, "NOT_RECORDED", "REFUSED") else registered.none { it.first == id }
                    }.take(3).forEach { id ->
                        if (!consent.containsKey(id)) {
                            Box(Modifier.alpha(0f).clearAndSetSemantics { semanticsTag = "q-consent-pending" }) {
                                ConsentQuestion(byId[id]?.name.orEmpty(), onAnswer = {})
                            }
                        } else ConsentQuestion(byId[id]?.name.orEmpty(), refused = consent[id] == "REFUSED", onAnswer = { state ->
                            if (inert) return@ConsentQuestion
                            if (state == null) {
                                val preticked = consent[id] != "REFUSED"
                                consent[id] = "SKIPPED"
                                if (preticked) scope.launch { v2.recordConsent(id, "GRANTED", ConsentBasis.PRETICKED_UNCHANGED.wire) }
                            } else {
                                consent[id] = "SKIPPED"
                                scope.launch { v2.recordConsent(id, state) }
                            }
                        })
                    }
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        SearchableMultiSelectField(
                            label = QuestionnaireCopy.s("start.crafts"),
                            options = craftsFor(craftCatalog + autoCrafts, form.crafts).map { SelectOption(it, it) },
                            selected = form.crafts.toSet(),
                            modifier = Modifier.testTag("q-crafts")
                        ) { chosen ->
                            if (inert) return@SearchableMultiSelectField
                            val ordered = form.crafts.filter { it in chosen } + chosen.filter { it !in form.crafts }
                            form = form.copy(crafts = ordered, craftsByHand = ordered.filter { c -> autoCrafts.none { it.equals(c, ignoreCase = true) } })
                        }
                        val craftsOwner = craftsRecordOwner(form, form.artisanIds.associateWith { byId[it]?.craft }, form.artisanIds.associateWith { byId[it]?.name.orEmpty() })
                        if (craftsOwner != null) ProvenanceTag(QuestionnaireCopy.t("fromRecordOf", "name" to craftsOwner))
                        else if (artisansPending) Box(Modifier.alpha(0f).clearAndSetSemantics { semanticsTag = "q-provenance-pending" }) {
                            ProvenanceTag(QuestionnaireCopy.t("fromRecordOf", "name" to " "))
                        }
                    }
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(QuestionnaireCopy.s("start.purpose"), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.field.muted)
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            SessionPurpose.entries.map { it.wire }.forEach { p ->
                                FilterChip(selected = form.purpose == p, onClick = { if (!inert) form = form.copy(purpose = p) }, label = { Text(QuestionnaireCopy.purposeLabel(p)) })
                            }
                        }
                    }
                    Column(Modifier.fillMaxWidth()) { key(round) { SessionPlaceField(
                        value = SessionWhere(form.place, form.location, form.statedPlace),
                        label = QuestionnaireCopy.s("start.place"),
                        onChange = { update -> val where = update(SessionWhere(form.place, form.location, form.statedPlace)); form = form.withWhere(where, workshop) },
                        trailingIcon = { PlaceFromDevice(onPlace = { if (!inert) form = form.copy(place = it, placeByHand = true) }, onError = onError) },
                        provenance = QuestionnaireCopy.t("fromThisWorkshop").takeIf { placeFromWorkshop(form, workshop) }
                    ) }
                        AddressMismatchNotice(
                            sentence = workshop?.let { form.addressMismatch(it)?.sentence(it.title) },
                            onTake = { workshop?.let { form = form.withWorkshopAddress(it) } },
                            onKeep = { form = form.copy(addressKept = form.addressMismatch(workshop) ?: form.addressKept) }
                        )
                        if (form.measuredBesideWorkshopAddress) Text(
                            QuestionnaireCopy.s("start.addressAndPoint"),
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.field.body,
                            modifier = Modifier.padding(top = 8.dp).testTag("q-address-and-point")
                        )
                    }
                    SearchableSelectField(
                        label = QuestionnaireCopy.s("start.language"),
                        options = SESSION_LANGUAGES,
                        selectedValue = form.languageCode,
                        includeNone = false,
                        searchable = true
                    ) { if (!inert) form = form.copy(languageCode = it) }
                    if (form.languageCode == "other") {
                        OutlinedTextField(
                            value = form.languageOther, onValueChange = { form = form.copy(languageOther = it.take(40)) },
                            label = { Text(QuestionnaireCopy.s("start.languageOther")) }, singleLine = true, modifier = Modifier.fillMaxWidth()
                        )
                    }
                    OutlinedTextField(
                        value = form.note, onValueChange = { form = form.copy(note = it.take(80)) },
                        label = { Text(QuestionnaireCopy.s("start.note")) },
                        placeholder = { Text(QuestionnaireCopy.s("start.notePlaceholder")) },
                        supportingText = { Text("${form.note.length}/80") },
                        singleLine = true, modifier = Modifier.fillMaxWidth()
                    )
                    SegmentedChoice(
                        label = QuestionnaireCopy.t("fieldRecordBy"),
                        options = recordByOptions(),
                        selectedValue = form.recordBy,
                        modifier = Modifier.testTag("q-record-by")
                    ) { if (!inert) form = form.copy(recordBy = it) }
                    Text(QuestionnaireCopy.s("start.titlePreview"), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.field.muted)
                    Text(form.titlePreview(workshop, byId, meName), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.field.body)
                    val problem = form.startProblem(workshop)
                    ActionRow(Modifier.fillMaxWidth()) {
                        Button(enabled = form.canStart && problem == null && !starting && !consentLoading, onClick = {
                            if (inert) return@Button
                            starting = true
                            scope.launch {
                                val match = if (form.artisanIds.isEmpty()) null else withTimeoutOrNull(4_000) {
                                    attempt {
                                        v2.api.openMatch(form.questionnaireId, form.workshopId.ifBlank { null }.takeUnless { QuestionnairePortal.FILES_UNDER_DESIGN_WORKSHOP }, form.artisanIds.joinToString(","), form.date.toString()).items.firstOrNull()
                                    }.getOrNull()
                                }
                                if (match != null) { openMatch = match; starting = false } else create()
                            }
                        }) { Text(QuestionnaireCopy.s("start.submit")) }
                    }
                    problem?.let {
                        Text(QuestionnaireCopy.s(it), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.field.muted, modifier = Modifier.testTag("q-start-missing"))
                    }
                }
            }
        }
    }

    if (leaving) {
        val stay = { leaving = false; scope.launch { sheet.show() }; Unit }
        QuestionnairePrompt(
            title = QuestionnaireCopy.s("start.leaveTitle"),
            body = QuestionnaireCopy.s("start.leaveBody"),
            buttons = listOf(
                PromptButton(QuestionnaireCopy.s("p13.discard"), onClick = ::dismiss),
                PromptButton(QuestionnaireCopy.s("start.keepDraft"), onClick = ::keepDraft),
                PromptButton(QuestionnaireCopy.s("start.keepEditing"), primary = true, onClick = stay)
            ),
            onDismiss = stay
        )
    }

    if (registering) RegisterArtisanDialog(onDismiss = { registering = false }) { artisan ->
        registering = false
        val localId = "local-" + SessionOutbox.newKey()
        registered = registered + (localId to artisan)
        form = form.copy(artisanIds = if (form.group) form.artisanIds + localId else listOf(localId), guests = if (form.group) form.guests else emptyList())
    }

    if (addingGuest) GuestDialog(
        title = QuestionnaireCopy.s("guest.someoneElse"),
        initialName = "", initialNotes = "",
        onDismiss = { addingGuest = false }
    ) { name, notes ->
        addingGuest = false
        val guest = StartGuest(QSubjects.newLocalGuest(), name, RespondentKind.GUEST.wire, notes)
        form = if (form.group) form.copy(guests = form.guests + guest) else form.copy(artisanIds = emptyList(), guests = listOf(guest))
    }

    openMatch?.let { match ->
        val lead = match.researchers.firstOrNull()?.name?.let(QuestionnaireCopy::firstName).orEmpty()
        val started = match.startedAt?.let { attempt { Instant.parse(it) }.getOrNull() } ?: Instant.now()
        OpenMatchPrompt(
            body = QuestionnaireCopy.p1Body(lead, match.participants.map { QuestionnaireCopy.firstName(it.name) }, started),
            onNew = { openMatch = null; starting = true; create() },
            onJoin = { openMatch = null; stored?.clear(last = true); onJoined(match) },
            onDismiss = { openMatch = null }
        )
    }
}

@Composable
fun GuestDialog(title: String, initialName: String, initialNotes: String, onDismiss: () -> Unit, onSave: (name: String, notes: String) -> Unit) {
    var name by remember { mutableStateOf(initialName) }
    var notes by remember { mutableStateOf(initialNotes) }
    var missing by remember { mutableStateOf(false) }
    val leave = askingToLeave(name != initialName || notes != initialNotes, onDismiss)
    QuestionnairePromptContent(
        title = title,
        onDismiss = leave,
        content = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = name, onValueChange = { name = it.take(120); missing = false },
                    label = { Text(QuestionnaireCopy.s("guest.name")) }, singleLine = true, modifier = Modifier.fillMaxWidth(),
                    isError = missing, supportingText = { if (missing) Text(QuestionnaireCopy.s("guest.needsName")) }
                )
                OutlinedTextField(
                    value = notes, onValueChange = { notes = it.take(2000) },
                    label = { Text(QuestionnaireCopy.s("guest.notes")) }, modifier = Modifier.fillMaxWidth()
                )
            }
        },
        buttons = listOf(
            PromptButton(QuestionnaireCopy.s("session.cancel"), onClick = leave),
            PromptButton(QuestionnaireCopy.s("save"), primary = true) {
                if (SessionOutbox.tidyName(name).isBlank() && initialName.isBlank()) missing = true else onSave(name, notes)
            }
        )
    )
}

private fun coverageLine(v2: QuestionnaireV2, form: StartForm, byId: Map<String, QArtisanOption>, sectionsTotal: Int?): String? {
    if (form.artisanIds.isEmpty() || form.questionnaireId.isBlank()) return null
    val workshopKey = form.workshopId.ifBlank { null }.takeUnless { QuestionnairePortal.FILES_UNDER_DESIGN_WORKSHOP }
    val cached = v2.coverage.get(form.questionnaireId, workshopKey) ?: return null
    val total = sectionsTotal?.takeIf { it > 0 } ?: return null
    val people = form.artisanIds.map { id ->
        val covered = cached.snapshot.takes.filter { it.artisanId == id && it.role == SubjectRole.ANSWERED.wire && it.targetKey.startsWith("S:") }
            .map { it.targetKey }.distinct().size
        QuestionnaireCopy.ArtisanCoverage(QuestionnaireCopy.firstName(byId[id]?.name.orEmpty()), covered)
    }
    return QuestionnaireCopy.coverageLine(people, total, v2.coverage.ageLabel(form.questionnaireId, workshopKey))
}

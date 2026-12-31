package com.fieldrepository.app.questionnaire.ui

import com.fieldrepository.app.data.Naming
import com.fieldrepository.app.data.attempt
import com.fieldrepository.app.questionnaire.data.QSessionLocation
import com.fieldrepository.app.questionnaire.data.SessionPurpose
import com.fieldrepository.app.questionnaire.data.RecordBy
import com.fieldrepository.app.questionnaire.data.writeFileAtomically
import com.fieldrepository.app.ui.StatedPlace
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.launch
import kotlinx.serialization.KSerializer
import kotlinx.serialization.Serializable
import kotlinx.serialization.descriptors.PrimitiveKind
import kotlinx.serialization.descriptors.PrimitiveSerialDescriptor
import kotlinx.serialization.descriptors.SerialDescriptor
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder
import kotlinx.serialization.json.Json
import java.io.File
import java.security.MessageDigest
import java.time.Instant
import java.time.LocalDate
import java.util.Locale

internal object DayAsText : KSerializer<LocalDate> {
    override val descriptor: SerialDescriptor = PrimitiveSerialDescriptor("DayAsText", PrimitiveKind.STRING)
    override fun serialize(encoder: Encoder, value: LocalDate) = encoder.encodeString(value.toString())
    override fun deserialize(decoder: Decoder): LocalDate = LocalDate.parse(decoder.decodeString())
}

internal fun QSessionLocation.stated(): StatedPlace = StatedPlace(
    state = state.orEmpty(), district = district.orEmpty(), village = village.orEmpty(), pincode = pincode.orEmpty(),
    pinLat = subjectLatitude?.let { String.format(Locale.ROOT, "%.6f", it) }.orEmpty(),
    pinLng = subjectLongitude?.let { String.format(Locale.ROOT, "%.6f", it) }.orEmpty()
)

@Serializable
data class StoredStart(val savedAt: String, val form: StartForm, val formChosen: Boolean = false) {
    fun reopened(now: Instant): StartForm {
        val today = now.atZone(Naming.IST).toLocalDate()
        val savedOn = attempt { Instant.parse(savedAt).atZone(Naming.IST).toLocalDate() }.getOrNull()
        val dated = if (form.date == savedOn) form.copy(date = today) else form
        val location = form.location
        val measured = location != null && form.pointSetBy == SetBy.PHONE
        val point = location.takeUnless { measured }
        val address = location?.stated() ?: form.statedPlace
        val stays = when {
            savedOn == today -> address
            form.addressSetBy == SetBy.WORKSHOP -> form.addressFromWorkshop
            form.addressSetBy == SetBy.PHONE && point == null -> StatedPlace()
            else -> address
        }
        return dated.copy(
            location = point?.withAddress(stays), statedPlace = if (location == null || measured) stays else form.statedPlace,
            pointSetBy = form.pointSetBy.takeUnless { measured }
        )
    }
}

internal fun StartForm.begun(prefilled: List<String>, today: LocalDate, workshopPlace: String?): Boolean =
    artisanIds != prefilled || group != (prefilled.size > 1) || guests.isNotEmpty() || date != today ||
        purpose != SessionPurpose.FIRST_SITTING.wire || recordBy != RecordBy.SECTION.wire ||
        languageCode.isNotBlank() || note.isNotBlank() || craftsByHand.isNotEmpty() ||
        (place.isNotBlank() && place.trim() != workshopPlace?.trim()) ||
        whereByHand

class StartDraftFile(folder: File, userId: String, prefilledArtisans: List<String>, prefilledForm: String?) {
    private val file = File(File(folder, DIRECTORY), "${segment(userId)}-${segment((prefilledArtisans + prefilledForm.orEmpty()).joinToString("|"))}.json")

    @Volatile private var closed = false

    suspend fun load(): StoredStart? {
        val found = CompletableDeferred<StoredStart?>()
        val _ = jobs.trySend {
            found.complete(attempt { file.takeIf { it.isFile }?.let { json.decodeFromString(StoredStart.serializer(), it.readText()) } }.getOrNull())
        }
        return found.await()
    }

    fun save(stored: StoredStart) {
        val _ = jobs.trySend { if (!closed) writeFileAtomically(file, json.encodeToString(StoredStart.serializer(), stored).toByteArray()) }
    }

    fun clear(last: Boolean = false) {
        if (last) closed = true
        val _ = jobs.trySend { file.delete() }
    }

    private companion object {
        const val DIRECTORY = "questionnaire-start-drafts"
        val json = Json { ignoreUnknownKeys = true; explicitNulls = false; encodeDefaults = true }
        val jobs = Channel<() -> Unit>(Channel.UNLIMITED)

        init {
            CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
                for (job in jobs) {
                    val _ = attempt { job() }
                }
            }
        }

        fun segment(text: String): String =
            MessageDigest.getInstance("SHA-256").digest(text.toByteArray()).take(12).joinToString("") { "%02x".format(it) }
    }
}

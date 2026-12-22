package com.fieldrepository.app.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import com.fieldrepository.app.data.ArtisanConsentAnswer
import com.fieldrepository.app.data.ConsentChoice
import com.fieldrepository.app.data.artisanConsentEntries
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.jsonPrimitive

@Stable
class NewArtisanConsents {
    var transcribe by mutableStateOf(ConsentChoice())
    var share by mutableStateOf<ConsentChoice?>(null)

    fun entries(): List<ArtisanConsentAnswer> = artisanConsentEntries(transcribe, share)

    internal fun saved(): JsonElement = JsonObject(mapOf("transcribe" to transcribe.saved(), "share" to (share?.saved() ?: JsonNull)))

    internal fun restore(element: JsonElement) {
        val fields = element as? JsonObject ?: return
        fields["transcribe"]?.restoredChoice()?.let { transcribe = it }
        fields["share"]?.restoredChoice()?.let { share = it }
    }
}

private fun ConsentChoice.saved(): JsonElement = JsonObject(mapOf("on" to JsonPrimitive(on), "touched" to JsonPrimitive(touched)))

private fun JsonElement.restoredChoice(): ConsentChoice? {
    val fields = this as? JsonObject ?: return null
    val on = fields["on"]?.jsonPrimitive?.booleanOrNull ?: return null
    return ConsentChoice(on = on, touched = !on || fields["touched"]?.jsonPrimitive?.booleanOrNull == true)
}

@Composable
fun rememberNewArtisanConsents(draft: FormDraft): NewArtisanConsents =
    remember(draft) { NewArtisanConsents().also { draft.bindCustom("consents", it::saved, it::restore) } }

@Composable
fun NewArtisanConsentRows(consents: NewArtisanConsents) {
    RecordingConsentChoice(consents.transcribe) { consents.transcribe = it }
    SharingConsentChoice(consents.share) { consents.share = it }
}

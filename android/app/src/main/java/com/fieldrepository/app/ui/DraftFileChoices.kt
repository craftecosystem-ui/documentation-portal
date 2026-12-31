package com.fieldrepository.app.ui

import com.fieldrepository.app.transcript.data.SpokenLanguageChoices
import com.fieldrepository.app.transcript.data.TranscribeChoices
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull

private const val TRANSCRIBE = "transcribe"

private const val LANGUAGE = "language"

internal fun draftFiles(addresses: List<String>): JsonObject = JsonObject(
    mapOf(
        "t" to JsonPrimitive("uris"),
        "v" to JsonArray(addresses.map { JsonPrimitive(it) }),
        TRANSCRIBE to JsonArray(addresses.map { JsonPrimitive(TranscribeChoices.isOn(it)) }),
        LANGUAGE to JsonArray(addresses.map { JsonPrimitive(SpokenLanguageChoices.forKey(it)) }),
    )
)

internal fun draftFilesBack(element: JsonElement): List<String>? {
    val kept = element as? JsonObject ?: return null
    fun list(name: String): List<JsonPrimitive?> = (kept[name] as? JsonArray)?.map { it as? JsonPrimitive }.orEmpty()
    if ((kept["t"] as? JsonPrimitive)?.contentOrNull != "uris" || kept["v"] !is JsonArray) return null
    val addresses = list("v").map { it?.contentOrNull ?: return null }
    val transcribe = list(TRANSCRIBE)
    val language = list(LANGUAGE)
    addresses.forEachIndexed { index, address ->
        if (transcribe.getOrNull(index)?.booleanOrNull == true) TranscribeChoices.set(address, true)
        language.getOrNull(index)?.contentOrNull?.let { SpokenLanguageChoices.set(address, it) }
    }
    return addresses
}

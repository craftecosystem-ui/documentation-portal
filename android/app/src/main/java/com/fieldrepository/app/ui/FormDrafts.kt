package com.fieldrepository.app.ui

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import com.fieldrepository.app.data.AppScope
import com.fieldrepository.app.data.DraftFiles
import com.fieldrepository.app.data.DraftMedia
import com.fieldrepository.app.data.DraftStore
import com.fieldrepository.app.data.DraftValues
import com.fieldrepository.app.data.FieldRepository
import com.fieldrepository.app.data.FormDraftFile
import com.fieldrepository.app.data.attempt
import com.fieldrepository.app.data.besideDraftKey
import com.fieldrepository.app.data.editDraftKey
import com.fieldrepository.app.data.newDraftPrefix
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.io.File
import java.io.FileOutputStream
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.UUID

class FormDraft internal constructor(
    val kind: String,
    val recordId: String?,
    internal val account: String,
    val parentId: String? = null,
    val parentLabel: String? = null
) {
    private class Binding(val save: () -> JsonElement?, val restore: (JsonElement) -> Unit)

    private val bindings = LinkedHashMap<String, Binding>()

    private val older = LinkedHashMap<String, () -> Unit>()

    fun whenOlderLacks(key: String, fill: () -> Unit) {
        older[key] = fill
    }

    internal var recordKey: String = recordId?.let(::editDraftKey) ?: newKey()

    internal fun newKey(): String = newDraftPrefix(parentId) + UUID.randomUUID()

    internal var offers by mutableStateOf<List<FormDraftFile>>(emptyList())

    internal var dirty = false

    internal var label = ""

    private var inHand: FormDraftFile? = null

    var decided by mutableStateOf(false)
        internal set

    @Volatile
    internal var generation = 0

    @Volatile
    internal var copies = LinkedHashMap<String, String>()

    fun <T> bind(key: String, state: MutableState<T>): MutableState<T> {
        bindings[key] = Binding(
            save = { DraftValues.encode(state.value) },
            restore = { element ->
                val decoded = DraftValues.decode(element)
                if (decoded !== DraftValues.Unparsed) {
                    @Suppress("UNCHECKED_CAST")
                    (state as MutableState<Any?>).value = decoded
                }
            }
        )
        return state
    }

    fun bindCustom(key: String, save: () -> JsonElement?, restore: (JsonElement) -> Unit) {
        bindings[key] = Binding(save, restore)
    }

    internal fun snapshot(): Map<String, JsonElement> =
        bindings.mapNotNull { (key, binding) -> attempt { binding.save() }.getOrNull()?.let { key to it } }.toMap()

    internal fun restore(fields: Map<String, JsonElement>) {
        fields.forEach { (key, value) -> bindings[key]?.let { val _ = attempt { it.restore(value) } } }
        older.forEach { (key, fill) -> if (key !in fields) { val _ = attempt { fill() } } }
    }

    internal fun file(
        fields: Map<String, JsonElement> = snapshot(),
        key: String = recordKey,
        owned: Collection<String> = copies.values
    ): FormDraftFile = FormDraftFile(
        formKind = kind,
        recordKey = key,
        label = label,
        savedAt = Instant.now().toString(),
        fields = fields,
        ownedFiles = owned.toList(),
        parentId = parentId,
        parentLabel = parentLabel
    )

    internal fun arrived(waiting: List<FormDraftFile>?) {
        if (recordId != null && (waiting == null || waiting.isNotEmpty())) recordKey = besideDraftKey(recordId)
        offers = waiting.orEmpty()
        decided = true
    }

    internal fun take(chosen: FormDraftFile): FormDraftFile? {
        val typed = if (dirty) file() else null
        generation++
        offers = listOfNotNull(typed ?: inHand) + offers.filter { it.recordKey != chosen.recordKey }
        recordKey = chosen.recordKey
        copies = LinkedHashMap(chosen.ownedFiles.associateBy { "file:$it" })
        inHand = chosen
        restore(chosen.fields)
        return typed
    }

    internal fun dismiss(unwanted: FormDraftFile) {
        offers = offers.filter { it.recordKey != unwanted.recordKey }
    }

    internal fun forget(): String {
        val key = recordKey
        generation++
        copies = LinkedHashMap()
        inHand = null
        decided = true
        recordKey = recordId?.let(::besideDraftKey) ?: newKey()
        return key
    }

    internal var onClear: (() -> Unit)? = null

    fun clear() {
        onClear?.invoke()
    }

    companion object {
        fun encodeUris(uris: List<Uri>): JsonElement = draftFiles(uris.map { it.toString() })

        fun decodeUris(element: JsonElement): List<Uri>? = draftFilesBack(element)?.map { Uri.parse(it) }

        fun encodeUriMap(map: Map<String, List<Uri>>): JsonElement =
            JsonObject(
                mapOf(
                    "t" to JsonPrimitive("urimap"),
                    "v" to JsonObject(map.mapValues { (_, uris) -> JsonArray(uris.map { JsonPrimitive(it.toString()) }) })
                )
            )

        fun decodeUriMap(element: JsonElement): Map<String, List<Uri>>? = attempt {
            val obj = element.jsonObject
            if (obj["t"]?.jsonPrimitive?.contentOrNull != "urimap") return null
            obj["v"]!!.jsonObject.mapValues { (_, list) -> list.jsonArray.map { Uri.parse(it.jsonPrimitive.content) } }
        }.getOrNull()
    }
}

private fun draftAccount(repository: FieldRepository): String = repository.cachedUser()?.id ?: "signed-out"

@Composable
fun rememberFormDraft(
    repository: FieldRepository,
    kind: String,
    recordId: String?,
    parentId: String? = null,
    parentLabel: String? = null
): FormDraft {
    val context = LocalContext.current.applicationContext
    val account = remember(repository) { draftAccount(repository) }
    val draft = remember(kind, recordId, account, parentId) { FormDraft(kind, recordId, account, parentId, parentLabel) }
    draft.onClear = {
        val key = draft.forget()
        AppScope.io.launch {
            val _ = attempt { DraftStore.delete(context, account, kind, key) }
        }
    }
    LaunchedEffect(draft) {
        draft.arrived(attempt { DraftStore.waiting(context, account, kind, recordId, parentId) }.getOrNull())
    }
    return draft
}

@Composable
fun FormDraftAutosave(draft: FormDraft, dirty: Boolean, label: String, debounceMillis: Long = 700) {
    val context = LocalContext.current.applicationContext
    val dirtyNow by rememberUpdatedState(dirty)
    val fieldFilled = LocalFieldFilled.current
    LaunchedEffect(draft) { snapshotFlow { draft.snapshot() }.drop(1).collect { fieldFilled() } }
    SideEffect {
        draft.dirty = dirty
        draft.label = label
    }
    LaunchedEffect(draft) {
        snapshotFlow { if (draft.decided && dirtyNow) draft.snapshot() else null }
            .savedAtPauses(debounceMillis, LONGEST_UNSAVED_MILLIS) { snapshot ->
                val generation = draft.generation
                val key = draft.recordKey
                val copies = draft.copies
                val fields = withContext(Dispatchers.IO) { keepFilesLocal(context, copies, snapshot) }
                val file = draft.file(fields, key, copies.values)
                DraftStore.locked {
                    if (draft.generation == generation) {
                        DraftFiles.write(DraftStore.root(context), draft.account, file)
                    }
                }
            }
    }
}

internal const val LONGEST_UNSAVED_MILLIS = 5_000L

internal suspend fun <T : Any> Flow<T?>.savedAtPauses(
    pauseMillis: Long,
    longestMillis: Long,
    now: () -> Long = { System.nanoTime() / 1_000_000 },
    save: suspend (T) -> Unit
) {
    var unsavedSince: Long? = null
    collectLatest { value ->
        if (value == null) {
            unsavedSince = null
            return@collectLatest
        }
        val since = unsavedSince ?: now().also { unsavedSince = it }
        delay(minOf(pauseMillis, since + longestMillis - now()).coerceAtLeast(0))
        withContext(NonCancellable) { save(value) }
        unsavedSince = null
    }
}

private fun keepFilesLocal(context: Context, copies: MutableMap<String, String>, fields: Map<String, JsonElement>): Map<String, JsonElement> {
    val authority = "${context.packageName}.fileprovider"
    fun local(uriString: String): String {
        val uri = Uri.parse(uriString)
        if (uri.authority == authority || uri.scheme == "file") return uriString
        copies[uriString]?.let { path -> return FileProvider.getUriForFile(context, authority, File(path)).toString() }
        return attempt {
            val name = context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                val i = c.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                if (i >= 0 && c.moveToFirst()) c.getString(i) else null
            }
            val target = DraftMedia.target(DraftStore.mediaDir(context), name)
            context.contentResolver.openInputStream(uri)!!.use { input ->
                FileOutputStream(target).use { output -> input.copyTo(output, 64 * 1024) }
            }
            copies[uriString] = target.absolutePath
            FileProvider.getUriForFile(context, authority, target).toString()
        }.getOrDefault(uriString)
    }
    fun walk(element: JsonElement): JsonElement {
        if (element is JsonArray) return JsonArray(element.map(::walk))
        val obj = element as? JsonObject ?: return element
        return when (obj["t"]?.jsonPrimitive?.contentOrNull) {
            "uris" -> JsonObject(obj + ("v" to JsonArray(obj["v"]!!.jsonArray.map { JsonPrimitive(local(it.jsonPrimitive.content)) })))
            "urimap" -> JsonObject(
                obj + ("v" to JsonObject(obj["v"]!!.jsonObject.mapValues { (_, list) ->
                    JsonArray(list.jsonArray.map { JsonPrimitive(local(it.jsonPrimitive.content)) })
                }))
            )
            null -> JsonObject(obj.mapValues { (_, value) -> walk(value) })
            else -> obj
        }
    }
    return fields.mapValues { (_, value) -> walk(value) }
}

private val OFFER_TIME = DateTimeFormatter.ofPattern("d MMM, HH:mm")

@Composable
fun DraftOfferCard(draft: FormDraft) {
    draft.offers.forEach { offer -> key(offer.recordKey) { DraftOffer(draft, offer) } }
}

private fun keepTyped(context: Context, draft: FormDraft, typed: FormDraftFile, copies: MutableMap<String, String>) {
    AppScope.io.launch {
        val _ = attempt {
            val kept = typed.copy(fields = keepFilesLocal(context, copies, typed.fields), ownedFiles = copies.values.toList())
            DraftStore.locked {
                if (draft.offers.any { it.recordKey == kept.recordKey } || draft.recordKey == kept.recordKey) {
                    DraftFiles.write(DraftStore.root(context), draft.account, kept)
                }
            }
            withContext(Dispatchers.Main) {
                draft.offers = draft.offers.map { if (it.recordKey == kept.recordKey) kept else it }
            }
        }
    }
}

@Composable
private fun DraftOffer(draft: FormDraft, offer: FormDraftFile) {
    val context = LocalContext.current.applicationContext
    val savedAt = attempt { OFFER_TIME.format(Instant.parse(offer.savedAt).atZone(ZoneId.systemDefault())) }.getOrDefault("")
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(MaterialTheme.colorScheme.secondaryContainer, RoundedCornerShape(10.dp))
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Text(
            "Unsaved draft" +
                (offer.parentLabel?.takeIf { it.isNotBlank() }?.let { " for $it" } ?: "") +
                (offer.label.takeIf { it.isNotBlank() }?.let { " (“$it”)" } ?: "") +
                (if (savedAt.isNotBlank()) ", last changed $savedAt." else "."),
            color = MaterialTheme.colorScheme.onSecondaryContainer,
            style = MaterialTheme.typography.bodyMedium
        )
        ActionRow {
            Button(onClick = {
                val copies = draft.copies
                draft.take(offer)?.let { keepTyped(context, draft, it, copies) }
            }) { Text("Continue") }
            OutlinedButton(onClick = {
                draft.dismiss(offer)
                AppScope.io.launch { val _ = attempt { DraftStore.delete(context, draft.account, draft.kind, offer.recordKey) } }
            }) { Text("Discard") }
        }
    }
}

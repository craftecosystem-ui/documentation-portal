package com.fieldrepository.app.forms

import com.fieldrepository.app.data.attempt
import com.fieldrepository.app.data.errorBodyObject
import com.fieldrepository.app.data.httpRefusalSentence
import com.fieldrepository.app.data.isBareReasonPhrase
import com.fieldrepository.app.data.serverRefusalSentence
import com.fieldrepository.app.data.writeFileAtomically
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.Serializable
import java.io.File
import java.io.IOException
import java.time.Instant
import java.util.UUID
import com.fieldrepository.app.analytics.ScreenAction
import com.fieldrepository.app.analytics.sendQueued
import com.fieldrepository.app.analytics.trackAction

object StepState {
    const val PENDING = "PENDING"
    const val DONE = "DONE"
    const val FAILED = "FAILED"
}

class PermanentStepFailure(message: String) : Exception(message)

data class FormPassResult(val sent: Int, val failed: Int, val remaining: Int)

internal val formsJson = kotlinx.serialization.json.Json { ignoreUnknownKeys = true; encodeDefaults = true; explicitNulls = false }

object FormStepKind {
    const val FORM = "FORM"
    const val SECTION = "SECTION"
    const val QUESTION = "QUESTION"

    fun rank(kind: String): Int = when (kind) { FORM -> 0; SECTION -> 1; else -> 2 }
}

@Serializable
data class FormStep(
    val id: String,
    val kind: String,
    val localId: String,
    val parentId: String? = null,
    val idempotencyKey: String,
    val bodyJson: String,
    val createdAt: String,
    val state: String = StepState.PENDING,
    val failure: String? = null,
    val attempts: Int = 0,
    val ownerUserId: String? = null,
    val formId: String? = null
)

@Serializable
data class FormQueue(
    val ownerUserId: String? = null,
    val steps: List<FormStep> = emptyList(),
    val ids: Map<String, String> = emptyMap(),
    val bundleIds: Set<String> = emptySet(),
    val bundleIdsByOwner: Map<String, Set<String>> = emptyMap()
) {
    fun ownerOf(step: FormStep): String? = step.ownerUserId ?: ownerUserId

    fun belongsTo(step: FormStep, userId: String?): Boolean = ownerOf(step).let { it == null || it == userId }

    fun stepsOf(userId: String?): List<FormStep> = steps.filter { belongsTo(it, userId) }

    fun othersWaiting(userId: String?): Int {
        val waiting = steps.filter { it.state != StepState.DONE && !belongsTo(it, userId) }
        val ids = waiting.map { it.localId }.toSet()
        return waiting.count { it.parentId !in ids }
    }

    fun waiting(userId: String?): Int {
        val waiting = steps.filter { it.state != StepState.DONE && belongsTo(it, userId) }
        return waiting.map { formOf(it) }.distinct().size
    }

    fun formOf(step: FormStep): String {
        val form = step.formId ?: formAbove(step) ?: step.localId
        return resolve(form) ?: form
    }

    fun formAbove(step: FormStep): String? {
        val parentId = step.parentId ?: return null
        val parent = steps.firstOrNull { it.localId == parentId } ?: return parentId
        return if (parent.kind == FormStepKind.FORM) parentId else parent.formId ?: parent.parentId
    }

    fun refusals(userId: String?): Map<String, String> = stepsOf(userId)
        .filter { it.state == StepState.FAILED }
        .sortedWith(compareBy<FormStep> { FormStepKind.rank(it.kind) }.thenBy { it.createdAt })
        .groupBy(::formOf)
        .mapValues { (_, refused) -> refused.firstNotNullOfOrNull { it.failure?.takeIf(String::isNotBlank) } ?: FormsCopy.REFUSED_NO_REASON }

    fun holdsBundle(bundleId: String, userId: String?): Boolean =
        bundleId in bundleIdsByOwner[userId.orEmpty()].orEmpty() ||
            (bundleId in bundleIds && (ownerUserId == null || ownerUserId == userId))

    fun resolve(id: String): String? = ids[id] ?: id.takeUnless { isLocal(it) }

    fun ordered(): List<FormStep> = steps.sortedWith(compareBy<FormStep> { FormStepKind.rank(it.kind) }.thenBy { it.createdAt }.thenBy { it.id })

    val pending: List<FormStep> get() = steps.filter { it.state == StepState.PENDING }
    val failed: List<FormStep> get() = steps.filter { it.state == StepState.FAILED }

    companion object {
        fun isLocal(id: String): Boolean = id.startsWith("local-")
    }
}

interface FormTransport {
    suspend fun createForm(idempotencyKey: String, body: QFormCreate): String
    suspend fun createSection(idempotencyKey: String, body: QSectionCreate): String
    suspend fun createQuestion(idempotencyKey: String, body: QQuestionCreate): String
}

interface FormQueueStore {
    suspend fun read(): FormQueue
    suspend fun write(queue: FormQueue)
}

class FileFormQueueStore(private val file: File) : FormQueueStore {
    override suspend fun read(): FormQueue =
        file.takeIf { it.isFile }?.let { held ->
            attempt { formsJson.decodeFromString(FormQueue.serializer(), held.readText()) }.getOrElse {
                val _ = attempt { held.renameTo(File(held.parentFile, held.name + ".damaged-${System.currentTimeMillis()}")) }
                null
            }
        } ?: FormQueue()

    override suspend fun write(queue: FormQueue) {
        file.parentFile?.mkdirs()
        writeFileAtomically(file, formsJson.encodeToString(FormQueue.serializer(), queue).toByteArray())
    }
}

class InMemoryFormQueueStore(private var queue: FormQueue = FormQueue()) : FormQueueStore {
    override suspend fun read(): FormQueue = queue
    override suspend fun write(queue: FormQueue) { this.queue = queue }
}

class FormAuthoringOutbox(private val store: FormQueueStore, private val clock: () -> Instant = Instant::now) {
    private val lock = Mutex()

    private fun newKey() = UUID.randomUUID().toString()

    private suspend fun change(block: (FormQueue) -> FormQueue): FormQueue = lock.withLock { block(store.read()).also { store.write(it) } }

    suspend fun queue(): FormQueue = lock.withLock { store.read() }

    suspend fun resolveFormId(id: String): String? = queue().resolve(id)

    suspend fun queueForm(body: QFormCreate, ownerUserId: String?): String {
        val localId = "local-form-" + newKey()
        change { q ->
            q.copy(
                steps = q.steps + FormStep(
                    newKey(), FormStepKind.FORM, localId, null, newKey(), formsJson.encodeToString(QFormCreate.serializer(), body), clock().toString(),
                    ownerUserId = ownerUserId
                )
            )
        }
        trackAction(ScreenAction.SAVE)
        return localId
    }

    private suspend fun addUnder(step: FormStep) = change { q ->
        val parent = q.steps.firstOrNull { it.localId == step.parentId }
        q.copy(steps = q.steps + step.copy(ownerUserId = step.ownerUserId ?: parent?.let(q::ownerOf), formId = step.formId ?: q.formAbove(step)))
    }

    suspend fun queueSection(formId: String, code: String, title: String, sortOrder: Int?, ownerUserId: String? = null): String {
        val localId = "local-section-" + newKey()
        val body = QSectionCreate(questionnaireId = formId, code = code.trim(), title = title.trim(), sortOrder = sortOrder)
        addUnder(FormStep(newKey(), FormStepKind.SECTION, localId, formId, newKey(), formsJson.encodeToString(QSectionCreate.serializer(), body), clock().toString(), ownerUserId = ownerUserId))
        trackAction(ScreenAction.SAVE)
        return localId
    }

    suspend fun queueQuestion(sectionId: String, prompt: String, helpText: String?, isRequired: Boolean, sortOrder: Int?, artisanField: String? = null, ownerUserId: String? = null, formId: String? = null): String {
        val localId = "local-question-" + newKey()
        val body = QQuestionCreate(sectionId = sectionId, prompt = prompt.trim(), helpText = helpText?.trim()?.ifBlank { null }, isRequired = isRequired, sortOrder = sortOrder, artisanField = artisanField)
        addUnder(FormStep(newKey(), FormStepKind.QUESTION, localId, sectionId, newKey(), formsJson.encodeToString(QQuestionCreate.serializer(), body), clock().toString(), ownerUserId = ownerUserId, formId = formId))
        trackAction(ScreenAction.SAVE)
        return localId
    }

    suspend fun queueBundle(bundle: FormBundle, ownerUserId: String?, bundleId: String? = bundle.bundleId): String? {
        if (bundleId != null && queue().holdsBundle(bundleId, ownerUserId)) return null
        val formId = queueForm(QFormCreate(title = bundle.form.title, description = bundle.form.description, kind = bundle.form.kind), ownerUserId)
        val sorted = bundle.sections.sortedBy { it.sortOrder }
        sorted.forEachIndexed { index, section ->
            val sectionId = queueSection(formId, section.code, section.title, index + 1, ownerUserId)
            bundle.questions.filter { it.sectionCode == section.code }.sortedBy { it.sortOrder }.forEachIndexed { qi, question ->
                queueQuestion(sectionId, question.prompt, question.helpText, question.isRequired, qi + 1, question.artisanField, ownerUserId)
            }
        }
        if (bundleId != null) change { q ->
            val key = ownerUserId.orEmpty()
            q.copy(bundleIdsByOwner = q.bundleIdsByOwner + (key to q.bundleIdsByOwner[key].orEmpty() + bundleId))
        }
        return formId
    }

    suspend fun retry(stepId: String, ownerUserId: String?) = change { q -> q.copy(steps = q.steps.map { if (it.id == stepId && q.belongsTo(it, ownerUserId)) it.copy(state = StepState.PENDING, failure = null, attempts = 0) else it }) }

    suspend fun refusals(ownerUserId: String?): Map<String, String> = queue().refusals(ownerUserId)

    suspend fun retryForm(formId: String, ownerUserId: String?) = change { q ->
        q.copy(steps = q.steps.map {
            if (it.state == StepState.FAILED && q.belongsTo(it, ownerUserId) && q.formOf(it) == formId) it.copy(state = StepState.PENDING, failure = null, attempts = 0) else it
        })
    }

    suspend fun discard(stepId: String, ownerUserId: String?) = change { q ->
        val own = q.stepsOf(ownerUserId)
        val gone = mutableSetOf(own.firstOrNull { it.id == stepId }?.localId ?: return@change q)
        var grew = true
        while (grew) {
            val more = own.filter { it.parentId in gone && it.localId !in gone }.map { it.localId }
            grew = more.isNotEmpty(); gone += more
        }
        q.copy(steps = q.steps.filterNot { it.localId in gone })
    }

    suspend fun sync(transport: FormTransport, ownerUserId: String?, stillSignedIn: () -> Boolean = { true }): FormPassResult =
        sendQueued { syncPass(transport, ownerUserId, stillSignedIn) }

    private suspend fun syncPass(transport: FormTransport, ownerUserId: String?, stillSignedIn: () -> Boolean): FormPassResult {
        var sent = 0
        val start = queue()
        for (step in start.ordered()) {
            if (!stillSignedIn()) break
            val q = queue()
            val current = q.steps.firstOrNull { it.id == step.id } ?: continue
            if (current.state != StepState.PENDING || !q.belongsTo(current, ownerUserId)) continue
            val parent = current.parentId?.let { q.resolve(it) }
            if (current.parentId != null && parent == null) continue
            val serverId = try {
                when (current.kind) {
                    FormStepKind.FORM -> transport.createForm(current.idempotencyKey, formsJson.decodeFromString(QFormCreate.serializer(), current.bodyJson))
                    FormStepKind.SECTION -> transport.createSection(
                        current.idempotencyKey, formsJson.decodeFromString(QSectionCreate.serializer(), current.bodyJson).copy(questionnaireId = parent!!)
                    )
                    else -> transport.createQuestion(
                        current.idempotencyKey, formsJson.decodeFromString(QQuestionCreate.serializer(), current.bodyJson).copy(sectionId = parent!!)
                    )
                }
            } catch (refused: PermanentStepFailure) {
                change { x -> x.copy(steps = x.steps.map { if (it.id == current.id) it.copy(state = StepState.FAILED, failure = refused.message, attempts = it.attempts + 1) else it }) }
                continue
            } catch (transient: IOException) {
                change { x -> x.copy(steps = x.steps.map { if (it.id == current.id) it.copy(attempts = it.attempts + 1) else it }) }
                break
            }
            change { x -> x.copy(ids = x.ids + (current.localId to serverId), steps = x.steps.map { if (it.id == current.id) it.copy(state = StepState.DONE) else it }) }
            sent++
        }
        val end = queue().let { it.copy(steps = it.stepsOf(ownerUserId)) }
        change { x -> x.copy(steps = x.steps.filterNot { it.state == StepState.DONE }) }
        return FormPassResult(sent, end.failed.size, end.pending.size)
    }

    suspend fun waiting(ownerUserId: String?): Int = queue().waiting(ownerUserId)

    suspend fun othersWaiting(ownerUserId: String?): Int = queue().othersWaiting(ownerUserId)

    suspend fun localForms(ownerUserId: String?): List<QForm> {
        val q = queue().let { it.copy(steps = it.stepsOf(ownerUserId)) }
        return q.steps.filter { it.kind == FormStepKind.FORM && q.ids[it.localId] == null }.map { step ->
            val body = formsJson.decodeFromString(QFormCreate.serializer(), step.bodyJson)
            val sections = localSections(q, step.localId)
            QForm(
                id = step.localId, title = body.title, description = body.description, kind = body.kind,
                ownerId = q.ownerOf(step), sectionCount = sections.size, questionCount = sections.sumOf { it.questions.size },
                sections = sections, createdAt = step.createdAt
            )
        }
    }

    suspend fun pendingSectionsOf(formId: String, ownerUserId: String?): List<QFormSection> =
        localSections(queue().let { it.copy(steps = it.stepsOf(ownerUserId)) }, formId)

    private fun localSections(q: FormQueue, formId: String): List<QFormSection> =
        q.steps.filter { it.kind == FormStepKind.SECTION && (it.parentId == formId || q.resolve(it.parentId.orEmpty()) == formId) && q.ids[it.localId] == null }
            .map { s ->
                val body = formsJson.decodeFromString(QSectionCreate.serializer(), s.bodyJson)
                QFormSection(
                    id = s.localId, code = body.code, title = body.title, sortOrder = body.sortOrder ?: 0,
                    questions = q.steps.filter { it.kind == FormStepKind.QUESTION && it.parentId == s.localId }.map { qs ->
                        val qb = formsJson.decodeFromString(QQuestionCreate.serializer(), qs.bodyJson)
                        QFormQuestion(id = qs.localId, sectionId = s.localId, sectionCode = body.code, prompt = qb.prompt, helpText = qb.helpText, isRequired = qb.isRequired, sortOrder = qb.sortOrder ?: 0)
                    }
                )
            }
}

class ApiFormTransport(private val api: QuestionnaireFormsApi) : FormTransport {
    private suspend fun <T> call(block: suspend () -> T): T = try {
        block()
    } catch (http: retrofit2.HttpException) {
        val code = http.code()
        if (code in 400..499 && code != 408 && code != 429) {
            val raw = attempt { http.response()?.errorBody()?.string() }.getOrNull()
            throw PermanentStepFailure(httpRefusalSentence(code, raw, "The server couldn't accept this form. Try again later."))
        }
        throw IOException(httpRefusalSentence(code, null, "Try again in a moment."), http)
    }

    override suspend fun createForm(idempotencyKey: String, body: QFormCreate): String = try {
        call { api.createForm(idempotencyKey, body).id }
    } catch (refused: PermanentStepFailure) {
        if (body.kind == null) throw refused
        call { api.createForm("$idempotencyKey-k", body.copy(kind = null)).id }
    }
    override suspend fun createSection(idempotencyKey: String, body: QSectionCreate): String = call { api.createSection(idempotencyKey, body).id }
    override suspend fun createQuestion(idempotencyKey: String, body: QQuestionCreate): String = call { api.createQuestion(idempotencyKey, body).id }
}

fun apiDetail(http: retrofit2.HttpException): String? = attempt {
    serverRefusalSentence(errorBodyObject(http.response()?.errorBody()?.string()))
}.getOrNull()?.takeUnless { it.isBlank() || it.isBareReasonPhrase() }

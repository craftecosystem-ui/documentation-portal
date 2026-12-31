package com.fieldrepository.app.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.fieldrepository.app.ArtisanForm
import com.fieldrepository.app.MultiNoteInput
import com.fieldrepository.app.data.ApiClient
import com.fieldrepository.app.data.ArtisanDetailDto
import com.fieldrepository.app.data.DraftStore
import com.fieldrepository.app.data.DraftValues
import com.fieldrepository.app.data.FieldRepository
import com.fieldrepository.app.data.FormDraftFile
import com.fieldrepository.app.data.TokenStore
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.time.Instant

private const val KIND = "late-note-test"

private const val ARTISAN = "artisan"

private const val RECORD = "late-note"

private const val SPOKEN = "a minute of speech"

@RunWith(AndroidJUnit4::class)
class LateNoteUiTest {
    @get:Rule
    val compose = createComposeRule()

    private val context = InstrumentationRegistry.getInstrumentation().targetContext.applicationContext
    private val repository = TokenStore(context).let { FieldRepository(ApiClient.create(it), it) }
    private val account = repository.cachedUser()?.id ?: "signed-out"

    @After
    fun forgetTheDrafts() = runBlocking {
        listOf(KIND, ARTISAN).forEach { kind -> kept(kind).forEach { DraftStore.delete(context, account, kind, it.recordKey) } }
    }

    private suspend fun kept(kind: String) = DraftStore.waiting(context, account, kind, RECORD)

    private fun keepDraft(kind: String, fields: Map<String, Any>) = runBlocking {
        DraftStore.write(
            context, account,
            FormDraftFile(
                formKind = kind, recordKey = "rec-$RECORD", savedAt = Instant.now().toString(),
                fields = fields.mapValues { DraftValues.encode(it.value)!! }
            )
        )
    }

    private fun keptNote(kind: String = KIND): String = runBlocking {
        DraftStore.read(context, account, kind, "rec-$RECORD")?.fields?.get("notes")?.let { DraftValues.decode(it) as? String }.orEmpty()
    }

    private fun field(text: String) = compose.onAllNodes(hasSetTextAction() and hasText(text, substring = true))

    private fun waitForField(text: String) = compose.waitUntil(10_000) { field(text).fetchSemanticsNodes().isNotEmpty() }

    private fun continueTheDraft() {
        compose.waitUntil(10_000) { compose.onAllNodes(hasText("Continue")).fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithText("Continue").performClick()
    }

    @Composable
    private fun Form() {
        val draft = rememberFormDraft(repository, KIND, RECORD)
        val note = remember { draft.bind("notes", mutableStateOf("")) }
        Column {
            DraftOfferCard(draft)
            MultiNoteInput(value = note.value, dictate = false) { note.value = it }
            FormDraftAutosave(draft, dirty = note.value.isNotBlank(), label = KIND)
        }
    }

    @Test
    fun aRestoredDraftShowsItsNoteAndTypingAddsToIt() {
        keepDraft(KIND, mapOf("notes" to SPOKEN))
        var open by mutableStateOf(true)
        compose.setContent { FieldRepositoryTheme(darkTheme = false) { if (open) Form() } }
        continueTheDraft()
        waitForField(SPOKEN)
        field(SPOKEN)[0].performTextInput("typed later ")
        compose.waitUntil(10_000) { "typed later" in keptNote() }
        assertTrue("Typing erased the restored note: ${keptNote()}", SPOKEN in keptNote())
        open = false
        compose.waitForIdle()
        open = true
        continueTheDraft()
        waitForField("typed later")
        waitForField(SPOKEN)
    }

    private fun waitForOffers(count: Int) =
        compose.waitUntil(10_000) { compose.onAllNodes(hasText("Continue")).fetchSemanticsNodes().size == count }

    @Test
    fun wordsTypedBesideAnUnansweredDraftAreOfferedWithIt() {
        keepDraft(KIND, mapOf("notes" to SPOKEN))
        var open by mutableStateOf(true)
        compose.setContent { FieldRepositoryTheme(darkTheme = false) { if (open) Form() } }
        waitForOffers(1)
        compose.onAllNodes(hasSetTextAction())[0].performTextInput("typed first")
        compose.waitUntil(10_000) { runBlocking { kept(KIND).size == 2 } }
        assertTrue("The older draft was written over: ${keptNote()}", keptNote() == SPOKEN)
        open = false
        compose.waitForIdle()
        open = true
        waitForOffers(2)
        compose.onAllNodes(hasText("Continue"))[0].performClick()
        waitForField("typed first")
        waitForOffers(1)
        compose.onNodeWithText("Discard").performClick()
        waitForOffers(0)
        compose.waitUntil(10_000) { runBlocking { kept(KIND).size == 1 } }
        waitForField("typed first")
    }

    @Test
    fun aSavedArtisanShowsWhatWasChangedSinceTheLastSaveInEveryField() {
        keepDraft(
            ARTISAN,
            mapOf(
                "name" to "Asha Devi", "address" to "new lane", "notes" to "server note $SPOKEN",
                "dosItems" to listOf("dry in the shade", "stack loosely"),
            ),
        )
        val saved = ArtisanDetailDto(
            id = RECORD, name = "Asha", address = "old lane", notes = "server note", dos = "dry in the shade",
        )
        compose.setContent {
            FieldRepositoryTheme(darkTheme = false) {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    ArtisanForm(repository, emptyList(), editing = saved, onDone = {}, onError = {})
                }
            }
        }
        waitForField("old lane")
        continueTheDraft()
        listOf("server note $SPOKEN", "Asha Devi", "new lane", "stack loosely").forEach(::waitForField)
        field(SPOKEN)[0].performScrollTo().performTextInput("typed later ")
        compose.waitUntil(10_000) { "typed later" in keptNote(ARTISAN) }
        listOf("server note", SPOKEN).forEach { assertTrue("Typing erased $it: ${keptNote(ARTISAN)}", it in keptNote(ARTISAN)) }
    }

    @Test
    fun aRecordsNoteThatComesLateIsKeptWhenOneTypes() {
        var stored by mutableStateOf("")
        compose.setContent {
            FieldRepositoryTheme(darkTheme = false) {
                MultiNoteInput(value = stored, resetKey = "the same step", dictate = false) { stored = it }
            }
        }
        compose.waitForIdle()
        stored = SPOKEN
        waitForField(SPOKEN)
        compose.onNodeWithText("Add note").performClick()
        compose.onAllNodes(hasSetTextAction()).assertCountEquals(2)
        compose.onAllNodes(hasSetTextAction())[1].performTextInput("typed later")
        compose.waitForIdle()
        assertTrue("The late note was lost: $stored", stored == "$SPOKEN\n\ntyped later")
    }
}

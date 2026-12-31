package com.fieldrepository.app.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.fieldrepository.app.MultiNoteInput
import com.fieldrepository.app.data.ApiClient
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

private const val RECORD = "one"

private const val SPOKEN = "a minute of speech"

@RunWith(AndroidJUnit4::class)
class LateNoteUiTest {
    @get:Rule
    val compose = createComposeRule()

    private val context = InstrumentationRegistry.getInstrumentation().targetContext.applicationContext
    private val repository = TokenStore(context).let { FieldRepository(ApiClient.create(it), it) }
    private val account = repository.cachedUser()?.id ?: "signed-out"

    @After
    fun forgetTheDraft() {
        val _ = runBlocking { DraftStore.delete(context, account, KIND, "rec-$RECORD") }
    }

    private fun keptNote(): String = runBlocking {
        DraftStore.read(context, account, KIND, "rec-$RECORD")?.fields?.get("notes")?.let { DraftValues.decode(it) as? String }.orEmpty()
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
        runBlocking {
            DraftStore.write(
                context, account,
                FormDraftFile(
                    formKind = KIND, recordKey = "rec-$RECORD", savedAt = Instant.now().toString(),
                    fields = mapOf("notes" to DraftValues.encode(SPOKEN)!!)
                )
            )
        }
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

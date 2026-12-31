package com.fieldrepository.app.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class FormFieldsKeptTest {
    private val main = repoSource(
        "android/app/src/main/java/com/fieldrepository/app/MainActivity.kt",
        "src/main/java/com/fieldrepository/app/MainActivity.kt",
    )

    @Test
    fun everyFieldOfTheCraftFormIsKeptAndCounts() =
        everyFieldIsKeptAndCounts("CraftForm", atLeast = 10, notFields = setOf("access"), keptOnly = setOf("categoryId"))

    @Test
    fun everyFieldOfTheArtisanFormIsKeptAndCounts() = everyFieldIsKeptAndCounts(
        "ArtisanForm", atLeast = 24,
        notFields = setOf("craftOptions", "aadhaarDuplicate", "duplicateShown", "duplicateAcked"),
        keptOnly = setOf("lookupSettled"),
    )

    @Test
    fun everyFieldOfTheWorkshopFormIsKeptAndCounts() =
        everyFieldIsKeptAndCounts("WorkshopForm", atLeast = 10, notFields = setOf("access", "artisanSearch"))

    @Test
    fun everyFieldOfTheProductFormIsKeptAndCounts() =
        everyFieldIsKeptAndCounts("ProductForm", atLeast = 24, notFields = setOf("craftOptions", "markers"))

    @Test
    fun everyFieldOfTheToolFormIsKeptAndCounts() = everyFieldIsKeptAndCounts(
        "ToolForm", atLeast = 31,
        notFields = setOf("seededCraftIds", "seededArtisanIds", "craftOptions", "markers"),
        keptOnly = setOf("mirrorArmed"),
    )

    @Test
    fun everyFieldOfTheProcessFormIsKeptAndCounts() {
        everyFieldIsKeptAndCounts(
            "ProcessForm", atLeast = 9,
            notFields = setOf(
                "products", "artisans", "artisanListState", "artisanSeed", "existingPreMedia", "addMenu",
                "carriedProduct", "artisanProducts", "productsLoading",
            ),
        )
        val step = main.substringAfter("private class ProcessStepUi(").substringBefore("\n}\n")
        val fields = Regex("""va[rl] (\w+)""").findAll(step).map { it.groupValues[1] }
            .filterNot { it.endsWith("Error") || it.endsWith("Focus") || it in setOf("key", "existingMedia", "templateName") }.toList()
        val kept = main.substringAfter("private fun bindProcessSteps(").substringBefore("\n}\n")
        assertTrue("The step's fields were not found: $fields", fields.size >= 6)
        assertEquals("Fields of a step missing from the draft", emptyList<String>(), fields.filterNot { "step.$it" in kept })
    }

    @Test
    fun everythingChosenAboutAPhotographIsKept() {
        val media = main.substringAfter("internal class MediaCaptureState {").substringBefore("\n}\n")
        val chosen = Regex("""^    va[rl] (\w+)""", RegexOption.MULTILINE).findAll(media).map { it.groupValues[1] }
            .filterNot { it.startsWith("staged") }.toList()
        assertTrue("The choices were not found: $chosen", chosen.size >= 3)
        val kept = main.substringAfter("fun MediaCaptureState.draftInto(").substringBefore("\n}\n")
        assertEquals("Not put back", emptyList<String>(), chosen.filterNot { "$it = " in kept })
        assertEquals("Not in the draft", emptyList<String>(), chosen.filterNot { Regex("""encode\w*\((listOfNotNull\()?$it\)""").containsMatchIn(kept) })
    }

    private fun everyFieldIsKeptAndCounts(
        form: String,
        atLeast: Int,
        notFields: Set<String> = emptySet(),
        keptOnly: Set<String> = emptySet(),
    ) {
        val body = main.substringAfter(" fun $form(", "").substringBefore("\n}\n")
        val counting = checkNotNull(COUNTING.find(body)) { "$form has no signature of its fields." }.range.first
        val fields = REMEMBERED.findAll(body.substring(0, counting)).map { it.groupValues[1] }
            .filterNot { it.endsWith("Error") || it in NEVER_FIELDS || it in notFields }.toList()
        assertTrue("$form: only ${fields.size} fields were found: $fields", fields.size >= atLeast)
        val counted = body.substring(counting, body.indexOf("\n    )\n", body.indexOf("val dirty = ", counting)))
        assertEquals("$form: fields missing from the draft", emptyList<String>(), fields.filterNot { body.keeps(it) })
        assertEquals(
            "$form: fields that do not count as a change", emptyList<String>(),
            (fields - keptOnly).filterNot { Regex("""\b$it\b""").containsMatchIn(counted) },
        )
    }

    private fun String.keeps(field: String): Boolean =
        contains(".drafted(draft, \"$field\")") || contains("$field.draftInto(draft") ||
            contains("bindProcessSteps(draft, $field)") || contains("val $field = rememberNewArtisanConsents(draft)")

    private companion object {
        val REMEMBERED = Regex(
            """^    va[rl] (\w+)(?:: [^=\n]+)? (?:by|=) remember(?!FormDraft|FormCarry|CoroutineScope|ArtisanPicker)(?![^\n]*FocusRequester)""",
            RegexOption.MULTILINE,
        )
        val COUNTING = Regex("""val \w+Sig: \(\) -> String|fun formSignature\(\)|val initialSig =""")
        val NEVER_FIELDS = setOf("refusal", "saving", "canSetStatus", "another")
    }
}

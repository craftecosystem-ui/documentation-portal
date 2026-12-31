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
        everyFieldIsKeptAndCounts("ProductForm", atLeast = 25, notFields = setOf("craftOptions", "markers"), keptOnly = setOf("craftByHand"))

    @Test
    fun everyFieldOfTheToolFormIsKeptAndCounts() = everyFieldIsKeptAndCounts(
        "ToolForm", atLeast = 31,
        notFields = setOf("seededCraftIds", "seededArtisanIds", "craftOptions", "markers"),
        keptOnly = setOf("mirrorArmed", "craftsByHand"),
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
            .filterNot { it.startsWith("staged") || it == "stated" }.toList()
        assertTrue("The choices were not found: $chosen", chosen.size >= 3)
        val kept = main.substringAfter("fun MediaCaptureState.draftInto(").substringBefore("\n}\n")
        assertEquals("Not put back", emptyList<String>(), chosen.filterNot { "$it = " in kept })
        assertEquals("Not in the draft", emptyList<String>(), chosen.filterNot { Regex("""encode\w*\((listOfNotNull\()?$it\)""").containsMatchIn(kept) })
    }

    @Test
    fun everyFormWithAPlaceKeepsStateAndDistrictAndCountsThem() {
        assertTrue("stated.draftInto(draft, key)" in main.substringAfter("fun MediaCaptureState.draftInto(").substringBefore("\n}\n"))
        assertTrue("stated.reset()" in main.substringAfter("internal class MediaCaptureState {").substringBefore("\n}\n"))
        val steps = main.substringAfter("private fun bindProcessSteps(").substringBefore("\n}\n")
        assertTrue("step.media.stated.kept(" in steps && "media.stated.restoreFrom(" in steps)
        val places = Regex("""\n\s+(MediaCaptureSection|LocationAddressEditor|LocationFieldsSection)\(""").findAll(main).mapNotNull { call ->
            val form = Regex("""fun (\w+)\(""").findAll(main.substring(0, main.lastIndexOf("\n@Composable\n", call.range.first) + 400)).last().groupValues[1]
            if (form in setOf("LocationAddressEditor", "MediaCaptureSection")) return@mapNotNull null
            val body = main.substringAfter(" fun $form(").substringBefore("\n}\n")
            val given = main.substring(call.range.last, main.indexOf("onMessage", call.range.last) + 200)
            val holder = Regex("""media = ([\w.]+)""").find(given)?.groupValues?.get(1)?.takeIf { call.groupValues[1] == "MediaCaptureSection" }
            Triple(form, holder ?: "statedPlace", body)
        }.toList()
        assertTrue("Forms with a place found: ${places.map { it.first }}", places.map { it.first }.toSet().size >= 8)
        assertEquals(
            "Forms whose state and district are not in the draft", emptyList<String>(),
            places.filterNot { (_, holder, body) -> "$holder.draftInto(draft" in body || holder == "step.media" && "bindProcessSteps(draft, " in body }
                .map { "${it.first}: ${it.second}" },
        )
        assertEquals(
            "Forms where choosing them is no change", emptyList<String>(),
            places.filterNot { (_, holder, body) ->
                (if (holder == "statedPlace") "statedPlace.touched" else if (holder == "step.media") "it.media.stated.touched" else "$holder.stated.touched") in body
            }.map { "${it.first}: ${it.second}" },
        )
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

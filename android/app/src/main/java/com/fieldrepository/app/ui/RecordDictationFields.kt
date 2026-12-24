package com.fieldrepository.app.ui

enum class RecordFormKind { CRAFT, ARTISAN, WORKSHOP, PRODUCT, TOOL, PROCESS, MEDIA, LOCATION }

val RECORD_DICTATED: Map<RecordFormKind, Set<String>> = mapOf(
    RecordFormKind.CRAFT to setOf("name", "localName", "description"),
    RecordFormKind.ARTISAN to setOf("name", "localName", "place", "address", "notes"),
    RecordFormKind.WORKSHOP to setOf("title", "place", "description", "notes"),
    RecordFormKind.PRODUCT to setOf(
        "productName", "localName", "artisanName", "place",
        "timeTakenToCompleteProduct", "size",
        "rawMaterialsUsed", "mainToolsUsed", "productFunctionUse", "remarks",
    ),
    RecordFormKind.TOOL to setOf(
        "toolkitName", "localName", "englishName", "artisanName", "place",
        "processUsedIn", "material",
        "suggestionsForToolImprovement", "remarks",
    ),
    RecordFormKind.PROCESS to setOf("name", "notes", "stepName", "stepNotes"),
    RecordFormKind.MEDIA to setOf("mediaTitle", "caption"),
    RecordFormKind.LOCATION to setOf("village"),
)

fun recordDictates(kind: RecordFormKind, column: String): Boolean =
    RECORD_DICTATED[kind]?.contains(column) == true

fun recordDictationFor(kind: RecordFormKind): (String) -> Boolean =
    { column -> recordDictates(kind, column) }

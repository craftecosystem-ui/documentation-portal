package com.fieldrepository.app.ui

internal data class WorkshopChoice(val selectedId: String, val baselineId: String, val restored: Boolean = false) {
    fun kept(): List<String> = listOf(selectedId, baselineId)

    fun restored(kept: Any?): WorkshopChoice = when {
        kept is String -> copy(selectedId = kept, restored = true)
        kept is List<*> && kept.size == 2 ->
            WorkshopChoice(kept[0] as String, baselineId.ifBlank { kept[1] as String }, restored = true)
        else -> this
    }

    fun takesDefault(): Boolean = !restored && selectedId.isBlank()

    fun takesCarried(): Boolean = !restored && selectedId == baselineId
}

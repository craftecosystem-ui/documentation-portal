package com.fieldrepository.app.ui

import androidx.compose.runtime.mutableStateMapOf
import com.fieldrepository.app.data.DraftValues
import com.fieldrepository.app.data.InterviewResponseDto
import kotlinx.serialization.json.JsonElement

class InterviewAnswers(saved: List<InterviewResponseDto> = emptyList()) {
    private val texts = mutableStateMapOf<String, String>().apply {
        saved.forEach { response -> response.answerText?.let { put(response.questionId, it) } }
    }

    operator fun get(questionId: String): String = texts[questionId].orEmpty()

    operator fun set(questionId: String, text: String) {
        texts[questionId] = text
    }

    fun clear() = texts.clear()

    fun signature(): String =
        texts.toMap().filterValues { it.isNotEmpty() }.toSortedMap().entries.joinToString("|") { "${it.key}=${it.value}" }

    fun toDraft(): JsonElement? = DraftValues.encode(texts.toMap().filterValues { it.isNotEmpty() })

    fun fromDraft(element: JsonElement) {
        val kept = DraftValues.decode(element) as? Map<*, *> ?: return
        texts.clear()
        kept.forEach { (id, text) ->
            if (id is String && text is String) texts[id] = text
        }
    }
}

fun sectionsToFetch(isEdit: Boolean, chosen: String?, shown: String?): String? =
    chosen?.takeIf { !isEdit && it.isNotBlank() && it != shown }

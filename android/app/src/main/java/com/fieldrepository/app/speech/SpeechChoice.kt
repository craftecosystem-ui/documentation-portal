package com.fieldrepository.app.speech

import android.content.Context

enum class SpeechPackPlace { ABSENT, FIRST, LAST }

internal fun speechPackPlace(answers: Boolean, online: Boolean, phoneFirst: Boolean, stopped: Boolean): SpeechPackPlace = when {
    !answers -> SpeechPackPlace.ABSENT
    stopped -> SpeechPackPlace.LAST
    phoneFirst || !online -> SpeechPackPlace.FIRST
    else -> SpeechPackPlace.LAST
}

object SpeechChoice {
    private const val LAST_TAG = "last_tag"

    private fun preferences(context: Context) =
        context.applicationContext.getSharedPreferences("dictation_language", Context.MODE_PRIVATE)

    fun last(context: Context, among: List<String>): String =
        preferences(context).getString(LAST_TAG, null)?.takeIf { it in among } ?: among.first()

    fun phoneFirst(context: Context, language: SpeechLanguage): Boolean =
        preferences(context).getBoolean("phone_first_${language.tag}", language.phoneFirst)

    fun choosePhoneFirst(context: Context, language: SpeechLanguage, first: Boolean) =
        preferences(context).edit().putBoolean("phone_first_${language.tag}", first).apply()

    fun choose(context: Context, tag: String) = preferences(context).edit().putString(LAST_TAG, tag).apply()
}

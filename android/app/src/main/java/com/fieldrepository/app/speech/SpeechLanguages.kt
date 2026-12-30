package com.fieldrepository.app.speech

data class SpeechScore(
    val wordErrorPercent: Double,
    val characterErrorPercent: Double,
    val corpus: String,
    val sentences: Int,
    val referenceWords: Int,
)

data class SpeechLanguage(
    val tag: String,
    val name: String,
    val engineLanguage: String,
    val packId: String,
    val switchedOn: Boolean = false,
    val score: SpeechScore? = null,
) {
    init {
        require(!switchedOn || score != null) {
            "$name is switched on without a measured score. Until the accuracy table proves a " +
                "language, it stays with the engine the app already has."
        }
    }
}

val SPEECH_LANGUAGES: List<SpeechLanguage> = listOf(
    SpeechLanguage("hi-IN", "Hindi", "hi", "tinyasr-hi-mr-ur-0b8ad96c"),
    SpeechLanguage("mr-IN", "Marathi", "mr", "tinyasr-hi-mr-ur-0b8ad96c"),
    SpeechLanguage("ur-IN", "Urdu", "ur", "tinyasr-hi-mr-ur-0b8ad96c"),
    SpeechLanguage("bn-IN", "Bengali", "bn", "tinyasr-bn-0b8ad96c"),
    SpeechLanguage("gu-IN", "Gujarati", "gu", "tinyasr-gu-bn-pa-si-or-as-0b8ad96c"),
    SpeechLanguage("pa-IN", "Punjabi", "pa", "tinyasr-gu-bn-pa-si-or-as-0b8ad96c"),
    SpeechLanguage("or-IN", "Odia", "or", "tinyasr-gu-bn-pa-si-or-as-0b8ad96c"),
    SpeechLanguage("as-IN", "Assamese", "as", "tinyasr-gu-bn-pa-si-or-as-0b8ad96c"),
    SpeechLanguage("ta-IN", "Tamil", "ta", "tinyasr-ta-te-kn-ml-0b8ad96c"),
    SpeechLanguage("te-IN", "Telugu", "te", "tinyasr-ta-te-kn-ml-0b8ad96c"),
    SpeechLanguage("kn-IN", "Kannada", "kn", "tinyasr-ta-te-kn-ml-0b8ad96c"),
    SpeechLanguage("ml-IN", "Malayalam", "ml", "tinyasr-ta-te-kn-ml-0b8ad96c"),
    SpeechLanguage("en-IN", "English", "en", "tinyasr-en-es-it-pt-0b8ad96c"),
)

fun speechLanguagesOffered(
    tryOut: Boolean,
    languages: List<SpeechLanguage> = SPEECH_LANGUAGES,
): List<SpeechLanguage> = languages.filter { tryOut || it.switchedOn }

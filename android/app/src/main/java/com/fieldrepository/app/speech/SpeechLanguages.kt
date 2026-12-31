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
    val phoneFirst: Boolean = true,
    val liveBeam: Int = 4,
) {
    init {
        require(!switchedOn || score != null) {
            "$name is switched on without a measured score. Until the accuracy table proves a " +
                "language, it stays with the engine the app already has."
        }
    }
}

val SPEECH_LANGUAGES: List<SpeechLanguage> = listOf(
    SpeechLanguage(
        "hi-IN", "Hindi", "hi-Deva", "tinyasr-hi-mr-ur-0b8ad96c",
        switchedOn = true, score = SpeechScore(11.1, 4.1, "FLEURS test, read live", 265, 6_684),
    ),
    SpeechLanguage(
        "mr-IN", "Marathi", "mr-Deva", "tinyasr-hi-mr-ur-0b8ad96c",
        switchedOn = true, score = SpeechScore(19.8, 6.5, "FLEURS test, read live", 349, 6_775),
        phoneFirst = false,
    ),
    SpeechLanguage(
        "ur-IN", "Urdu", "ur", "tinyasr-hi-mr-ur-0b8ad96c",
        switchedOn = true, score = SpeechScore(13.9, 4.9, "FLEURS test, read live", 230, 6_585),
    ),
    SpeechLanguage(
        "bn-IN", "Bengali", "bn", "tinyasr-bn-0b8ad96c",
        switchedOn = true, score = SpeechScore(13.9, 4.2, "FLEURS test, read live", 349, 6_880),
        phoneFirst = false,
    ),
    SpeechLanguage(
        "gu-IN", "Gujarati", "gu", "tinyasr-gu-bn-pa-si-or-as-0b8ad96c",
        switchedOn = true, score = SpeechScore(17.7, 5.0, "FLEURS test, read live", 349, 7_408),
        phoneFirst = false, liveBeam = 1,
    ),
    SpeechLanguage(
        "pa-IN", "Punjabi", "pa", "tinyasr-gu-bn-pa-si-or-as-0b8ad96c",
        switchedOn = true, score = SpeechScore(17.8, 7.2, "FLEURS test, read live", 279, 7_050),
        liveBeam = 1,
    ),
    SpeechLanguage(
        "or-IN", "Odia", "or", "tinyasr-gu-bn-pa-si-or-as-0b8ad96c",
        switchedOn = true, score = SpeechScore(20.8, 5.4, "FLEURS test, read live", 334, 6_625),
        phoneFirst = false, liveBeam = 1,
    ),
    SpeechLanguage(
        "as-IN", "Assamese", "as", "tinyasr-gu-bn-pa-si-or-as-0b8ad96c",
        switchedOn = true, score = SpeechScore(20.4, 5.9, "FLEURS test, read live", 349, 6_800),
        liveBeam = 1,
    ),
    SpeechLanguage(
        "ta-IN", "Tamil", "ta", "tinyasr-ta-te-kn-ml-0b8ad96c",
        switchedOn = true, score = SpeechScore(27.4, 10.0, "FLEURS test, read live", 336, 5_636),
        phoneFirst = false,
    ),
    SpeechLanguage(
        "te-IN", "Telugu", "te", "tinyasr-ta-te-kn-ml-0b8ad96c",
        switchedOn = true, score = SpeechScore(22.3, 6.7, "FLEURS test, read live", 302, 5_118),
        phoneFirst = false,
    ),
    SpeechLanguage(
        "kn-IN", "Kannada", "kn", "tinyasr-ta-te-kn-ml-0b8ad96c",
        switchedOn = true, score = SpeechScore(18.3, 5.0, "FLEURS test, read live", 344, 5_594),
        phoneFirst = false,
    ),
    SpeechLanguage(
        "ml-IN", "Malayalam", "ml", "tinyasr-ta-te-kn-ml-0b8ad96c",
        switchedOn = true, score = SpeechScore(20.7, 5.2, "FLEURS test, read live", 344, 5_184),
        phoneFirst = false, liveBeam = 1,
    ),
    SpeechLanguage(
        "en-IN", "English", "en", "tinyasr-en-es-it-pt-0b8ad96c",
        switchedOn = true, score = SpeechScore(17.9, 8.8, "Common Voice 17 test, South Asian speakers, read live", 344, 3_285),
        phoneFirst = false,
    ),
)

fun speechLanguagesOffered(
    tryOut: Boolean,
    languages: List<SpeechLanguage> = SPEECH_LANGUAGES,
): List<SpeechLanguage> = languages.filter { tryOut || it.switchedOn }

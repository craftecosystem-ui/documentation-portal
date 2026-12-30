package com.fieldrepository.app.speech

import java.util.Locale

data class SpeechPackFile(
    val name: String,
    val sha256: String,
    val bytes: Long,
    val packedSha256: String,
    val packedBytes: Long,
) {
    val packedName: String get() = "$name.gz"
}

data class SpeechPack(val id: String, val model: SpeechPackFile, val voiceDetector: SpeechPackFile) {
    val files: List<SpeechPackFile> get() = listOf(model, voiceDetector)

    val bytes: Long get() = files.sumOf { it.bytes }

    val packedBytes: Long get() = files.sumOf { it.packedBytes }
}

const val SPEECH_PACK_CREDIT: String =
    "Speech packs: TinyASR by Telegram Messenger (Apache License 2.0), trained on YODAS v3 by ESPnet " +
        "(CC BY 3.0). Voice detection: Silero VAD (MIT)."

private const val MODEL_REVISION = "0b8ad96c"

private val VOICE_DETECTOR = SpeechPackFile(
    name = "silero_vad.onnx",
    sha256 = "f6f4407b41e05e277e7f5cfd9b9ae957b1dfe763c6076a934734c0b448e09b31",
    bytes = 2_204_103L,
    packedSha256 = "4f4fd094f7d05a852d037c5c190c91fd2c0b87047f4f788da63ad7322e7fbc13",
    packedBytes = 1_936_861L,
)

private fun pack(group: String, sha256: String, bytes: Long, packedSha256: String, packedBytes: Long) =
    SpeechPack(
        id = "tinyasr-$group-$MODEL_REVISION",
        model = SpeechPackFile("$group.tzf", sha256, bytes, packedSha256, packedBytes),
        voiceDetector = VOICE_DETECTOR,
    )

val SPEECH_PACKS: List<SpeechPack> = listOf(
    pack(
        group = "hi-mr-ur",
        sha256 = "8b936c34c4aa1857425c016e5e304db87419129d3509835fd539ade5ddd4a133",
        bytes = 42_916_681L,
        packedSha256 = "e3e961db0dfb0fc7508b70015280a1e7aae97d5a458840ca08b7d475e59a94ed",
        packedBytes = 31_845_582L,
    ),
    pack(
        group = "bn",
        sha256 = "4ffebaba81f6b29ea4a17e36c7027469b582ef53bd813c640176db3418bb8d04",
        bytes = 40_115_488L,
        packedSha256 = "acf676cdf33b97072f83224a5af7af105f1a4d86d7e448b6a4afc5d387cba791",
        packedBytes = 35_834_382L,
    ),
    pack(
        group = "gu-bn-pa-si-or-as",
        sha256 = "51e11a0bd0b8f4d5ca1f5fd30211fb9f5f06e9de6a19a7a14af079e7c96bbab1",
        bytes = 42_788_832L,
        packedSha256 = "5199fb8981ed019731d7baa1b078043607814b9c10ee76f0ef741a4583d9c83d",
        packedBytes = 38_290_793L,
    ),
    pack(
        group = "ta-te-kn-ml",
        sha256 = "f00f25e36f8c93b2fa5dc013551082da6084efc23154eab9f60aaf35500659e4",
        bytes = 43_324_246L,
        packedSha256 = "650a602c38c3472f0edc7aed79419fa059dc1b8887dc2e49e2333503add04853",
        packedBytes = 38_749_394L,
    ),
    pack(
        group = "en-es-it-pt",
        sha256 = "93d31b5893148bc52012611ad0075fd84d1b51eee5b32bac8fca39fa1c8afdf3",
        bytes = 36_923_569L,
        packedSha256 = "7f2dcfcf16abd076769291aff538afa48ae08697c1ec69b90c7b9896f28b2e20",
        packedBytes = 32_201_841L,
    ),
)

private val ENGINE_PROCESSORS = listOf("arm64-v8a", "armeabi-v7a")

private const val TRY_OUT_PROCESSOR = "x86_64"

fun speechEngineRunsOn(processors: List<String>, tryOut: Boolean): Boolean =
    processors.any { it in ENGINE_PROCESSORS || (tryOut && it == TRY_OUT_PROCESSOR) }

fun speechSize(bytes: Long): String = String.format(Locale.ROOT, "%.0f MB", bytes / 1_000_000.0)

fun speechPackSizes(pack: SpeechPack): String =
    "${speechSize(pack.packedBytes)} download, ${speechSize(pack.bytes)} on this phone."

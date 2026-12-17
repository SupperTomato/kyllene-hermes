package dev.hermeskotlin.core.voice.handsfree

import dev.hermeskotlin.core.voice.engines.*
import dev.hermeskotlin.core.voice.engines.SpeechModelProblem
import kotlinx.coroutines.flow.StateFlow

/** Where a pinned model pack is: not here, coming, here, or failed (with why). */
sealed interface HandsFreePackState {
    data object NotInstalled : HandsFreePackState
    data class Downloading(val done: Long, val total: Long) : HandsFreePackState
    data object Installed : HandsFreePackState
    data class Failed(val problem: SpeechModelProblem, val detail: String?) : HandsFreePackState
}

/** Where a pack's files come from: every file pinned to one commit with its size and hash, as the Kokoro pack is. */
data class HandsFreePackSpec(
    /** Its folder under the phone's models, and its id. */
    val id: String,
    /** The commit every file is pinned to; also written to the pack's `.ready` marker. */
    val revision: String,
    val files: List<KokoroFile>,
    val url: (KokoroFile) -> String,
) {
    val totalBytes: Long get() = files.sumOf { it.bytes }
}

/**
 * A model pack on this phone, downloaded only when the feature that needs it is switched on and the download asked
 * for: never in the APK, checked file by file against its pinned hash, deletable in one tap. Only Android's `full`
 * flavour has any (they need a native runtime it alone carries).
 */
interface HandsFreeModelPack {
    val spec: HandsFreePackSpec
    val state: StateFlow<HandsFreePackState>

    /** Where its files are once [HandsFreePackState.Installed]. */
    val folder: String

    fun metered(): Boolean

    fun freeBytes(): Long

    fun download()

    fun cancel()

    suspend fun delete()
}

/** The packs the hands-free listening features use; either may be missing (the `foss` flavour, the desktop). */
class HandsFreeModels(
    /** Silero VAD and Smart Turn, for the neural end of speech. */
    val endOfSpeech: HandsFreeModelPack?,
    /** A speaker-embedding model, for Voice Match. */
    val speaker: HandsFreeModelPack?,
)

/** The packs, pinned. */
object HandsFreePacks {
    /**
     * Silero VAD v5 (MIT) and Smart Turn v3.2 (BSD-2-Clause) as LiteRT models, converted from their published ONNX
     * files by `scripts/voice-models.py` in 0t2/hermes-talaria-android (MIT), at this commit. About 10 MB.
     */
    const val END_OF_SPEECH_REVISION = "3771345e520cc7cde39b67a59f44f47d99d64763"
    const val SILERO_FILE = "silero_vad.tflite"
    const val SMART_TURN_FILE = "smart_turn.tflite"

    val endOfSpeech = HandsFreePackSpec(
        id = "end-of-speech",
        revision = END_OF_SPEECH_REVISION,
        files = listOf(
            KokoroFile(SILERO_FILE, 1_255_964, "085ec61a420da3b9dee865309d3ffee9873677f70a1793ed6aacd1ef0d7688ed", sha256 = true),
            KokoroFile(SMART_TURN_FILE, 8_875_024, "f28fd3158d8eb68155bfa0813d9a423aa6c9a54d7c7696c0c02d764b2eb8e6df", sha256 = true),
        ),
        url = { "https://raw.githubusercontent.com/0t2/hermes-talaria-android/$END_OF_SPEECH_REVISION/app/src/main/assets/voice/${it.path}" },
    )

    /**
     * 3D-Speaker's CAM++ speaker-verification model (Apache-2.0), Chinese and English, as k2-fsa exports it for
     * sherpa-onnx, on Hugging Face at this commit. About 28 MB.
     */
    const val SPEAKER_REVISION = "7829dca2f727a909e19d85983779c16db91a8f98"
    const val SPEAKER_FILE = "3dspeaker_speech_campplus_sv_zh_en_16k-common_advanced.onnx"

    val speaker = HandsFreePackSpec(
        id = "voice-match",
        revision = SPEAKER_REVISION,
        files = listOf(
            KokoroFile(SPEAKER_FILE, 28_281_165, "53cab20ba8f2eb2f6e2d89ecc18e88ef3222169b61b4419cbc13666744a4574b", sha256 = true),
        ),
        url = { "https://huggingface.co/csukuangfj/speaker-embedding-models/resolve/$SPEAKER_REVISION/${it.path}" },
    )
}

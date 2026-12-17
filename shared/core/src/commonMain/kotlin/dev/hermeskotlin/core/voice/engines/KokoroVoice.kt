package dev.hermeskotlin.core.voice.engines

import dev.hermeskotlin.core.voice.SpeechPlayer
import kotlinx.coroutines.flow.StateFlow

/** One file of the Kokoro pack: [path] in it, [bytes] long, checked by [hash] (SHA-256 when [sha256], else git's SHA-1). */
data class KokoroFile(val path: String, val bytes: Long, val hash: String, val sha256: Boolean)

/** One Kokoro voice: its speaker [id] in the pack, a [name], and the [language] it reads ("en" or "zh"). */
data class KokoroSpeaker(val id: Int, val name: String, val language: String)

/**
 * The Kokoro v1.1 multilingual int8 voice pack (R3-12-12): k2-fsa's sherpa-onnx export on Hugging Face, every file
 * pinned to one commit with its size and hash ([KOKORO_PACK_FILES]), so nothing unchecked is ever loaded. About 215 MB;
 * it reads English and Mandarin offline. Never in the APK: downloaded only when asked, after its size is shown.
 */
object KokoroPack {
    const val HOST = "https://huggingface.co"
    const val REPOSITORY = "csukuangfj/kokoro-int8-multi-lang-v1_1"
    const val REVISION = "1355334be009ccce397060ee639a874137a128fa"

    val files: List<KokoroFile> by lazy { parseKokoroFiles(KOKORO_PACK_FILES) }
    val totalBytes: Long by lazy { files.sumOf { it.bytes } }

    fun url(file: KokoroFile): String = "$HOST/$REPOSITORY/resolve/$REVISION/${file.path}"

    /** The languages it reads. */
    val languages: Set<String> = setOf("en", "zh")

    /** The voices offered: the pack's English ones, and the first of its Mandarin ones. */
    val speakers: List<KokoroSpeaker> = listOf(
        KokoroSpeaker(0, "Maple", "en"),
        KokoroSpeaker(1, "Sol", "en"),
        KokoroSpeaker(2, "Vale (British)", "en"),
    ) + (1..6).map { KokoroSpeaker(2 + it, "Mandarin $it", "zh") }

    fun speaker(id: Int, language: String): KokoroSpeaker =
        speakers.firstOrNull { it.id == id && it.language == language } ?: speakers.first { it.language == language }
}

/** [text]: `path\tbytes\t(s|g)hash` lines. */
internal fun parseKokoroFiles(text: String): List<KokoroFile> = text.lines().mapNotNull { line ->
    val parts = line.split('\t')
    if (parts.size != 3 || parts[2].length < 2) return@mapNotNull null
    KokoroFile(parts[0], parts[1].toLong(), parts[2].substring(1), sha256 = parts[2][0] == 's')
}

/** Where the Kokoro pack is: not here, coming, here, or failed (with why). */
sealed interface KokoroState {
    data object NotInstalled : KokoroState
    data class Downloading(val done: Long, val total: Long) : KokoroState
    data object Installed : KokoroState
    data class Failed(val problem: SpeechModelProblem, val detail: String?) : KokoroState
}

/**
 * The Kokoro voice on this phone: its pack ([download], [delete]) and reading with it ([speak]). Only the `full`
 * flavour has one (sherpa-onnx's native library, 64-bit ARM); elsewhere there's none to ask for.
 */
interface KokoroVoice {
    val state: StateFlow<KokoroState>

    /** Why this phone can't run it; null when it can. */
    fun unsupported(): OnDeviceSpeechUnsupported?

    fun metered(): Boolean

    fun freeBytes(): Long

    fun download()

    fun cancel()

    suspend fun delete()

    /**
     * Reads [phrases] (text and language, "en" or "zh") through [player], each in the voice [speakerFor] picks, at
     * [speed]; the next is made while one plays. False when the pack isn't here or couldn't load.
     */
    suspend fun speak(phrases: List<Pair<String, String>>, player: SpeechPlayer, speed: Float, speakerFor: (String) -> Int): Boolean
}

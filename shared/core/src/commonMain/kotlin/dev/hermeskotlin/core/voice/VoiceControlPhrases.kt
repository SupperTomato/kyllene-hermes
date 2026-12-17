package dev.hermeskotlin.core.voice

import kotlin.concurrent.Volatile
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull

/**
 * What a whole utterance in the chained voice chat asks of the voice rather than of Hermes. Neither ends the chat:
 * saying "stop" (the stop phrases) does that.
 */
enum class VoiceControlPhrase {
    /** "Stop talking": the reply being read goes quiet, the chat listens again. */
    StopTalking,

    /** "Cancel that task": the turn Hermes is running stops, its voice too, and the chat listens again. */
    CancelTask,
}

/**
 * The control [transcript] is when it says nothing else ("Stop talking.", "okay, cancel that task", "别说了"), in any of
 * the app's languages; null for anything else. A whole utterance only: "stop talking about the weather and check my
 * calendar" is a request.
 */
fun voiceControlPhrase(transcript: String): VoiceControlPhrase? {
    var text = transcript.lowercase().replace(CONTROL_PUNCTUATION, " ").replace(CONTROL_SPACES, " ").trim()
    CONTROL_PREFIXES.firstOrNull { text.startsWith("$it ") }?.let { text = text.removePrefix(it).trim() }
    CONTROL_SUFFIXES.firstOrNull { text.endsWith(" $it") }?.let { text = text.removeSuffix(it).trim() }
    if (text.isEmpty()) return null
    // Chinese is said without spaces: the whole of it, as it is.
    val bare = text.replace(" ", "")
    return CONTROLS.entries.firstOrNull { (_, phrases) -> text in phrases || bare in phrases }?.key
}

private val CONTROL_PUNCTUATION = Regex("""[\p{P}\p{S}]+""")
private val CONTROL_SPACES = Regex("""\s+""")
private val CONTROL_PREFIXES = listOf("hey hermes", "hermes", "okay", "ok", "please", "just")
private val CONTROL_SUFFIXES = listOf("please", "now", "thanks", "thank you")

private val CONTROLS: Map<VoiceControlPhrase, Set<String>> = mapOf(
    VoiceControlPhrase.StopTalking to setOf(
        "stop talking", "stop speaking", "stop reading", "stop the reply", "be quiet", "quiet", "hush", "shush", "shh",
        "shut up", "enough", "that s enough", "that is enough", "skip", "skip it", "skip that",
        "hör auf zu reden", "hör auf zu sprechen", "sei still", "ruhe", "genug", "überspringen",
        "deja de hablar", "para de hablar", "cállate", "silencio", "basta", "salta",
        "arrête de parler", "tais toi", "taisez vous", "silence", "chut", "ça suffit", "passe",
        "ne beszélj", "hagyd abba a beszédet", "csend", "csitt", "elég", "ugorj",
        "pare de falar", "para de falar", "cala a boca", "silêncio", "chega", "pula",
        "别说了", "不要说了", "安静", "闭嘴", "停止朗读", "跳过", "够了",
    ),
    VoiceControlPhrase.CancelTask to setOf(
        "cancel that task", "cancel the task", "cancel this task", "cancel task", "cancel that", "cancel it",
        "stop the task", "stop that task", "stop this task", "stop working", "abort", "abort that", "abort the task",
        "forget it", "forget that", "scrap that",
        "brich die aufgabe ab", "aufgabe abbrechen", "brich das ab", "vergiss es", "vergiss das",
        "cancela la tarea", "cancela eso", "olvídalo", "olvida eso", "aborta",
        "annule la tâche", "annule ça", "annule", "laisse tomber", "oublie ça",
        "szakítsd meg a feladatot", "állítsd le a feladatot", "feladat megszakítása", "felejtsd el",
        "cancela a tarefa", "cancele a tarefa", "cancela isso", "esquece", "esqueça", "esquece isso",
        "取消任务", "取消这个任务", "取消", "停止任务", "别做了", "算了",
    ),
)

/**
 * The profile's own stop phrases (`voice.stop_phrases`), heard beside the built-in English ones ([isVoiceStopCommand]):
 * a phrase set there in any language ends the voice chat too. Set off there (an empty list), nothing said ends it.
 * Read at each voice chat's start, for that chat's profile; one chat runs at a time.
 */
object VoiceStopPhrases {
    /** Null: the built-in phrases only. Empty: none at all. Otherwise, these as well, in [stopPhraseKey] form. */
    @Volatile
    private var configured: Set<String>? = null

    /** [phrases] as the profile has them: null where it doesn't say (Hermes's default), empty where it turned them off. */
    fun configure(phrases: List<String>?) {
        configured = phrases?.map(::stopPhraseKey)?.filter { it.isNotEmpty() }?.toSet()
    }

    /** True or false where the profile's phrases decide [key] ([stopPhraseKey] form); null leaves it to the built-ins. */
    internal fun decide(key: String): Boolean? {
        val phrases = configured ?: return null
        if (phrases.isEmpty()) return false
        return if (key in phrases) true else null
    }
}

private val STOP_KEY_PUNCTUATION = Regex("""[\p{P}]+""")
private val STOP_KEY_SPACES = Regex("""\s+""")

/** A phrase as stop phrases are compared: lower case, punctuation as spaces, one space apart. */
internal fun stopPhraseKey(text: String): String =
    text.lowercase().replace(STOP_KEY_PUNCTUATION, " ").replace(STOP_KEY_SPACES, " ").trim()

/**
 * The profile's voice settings the phone follows, from `GET /api/config`'s `voice` section: its stop phrases, whether a
 * dictation is sent at once (`submit_mode`), and the longest recording. Read leniently, as Hermes reads them: a value of
 * the wrong kind counts as not set.
 */
data class VoiceGatewaySettings(
    /** `voice.stop_phrases`: null where it's absent or unreadable (Hermes's default), empty where they're turned off. */
    val stopPhrases: List<String>? = null,
    /** `voice.submit_mode` is `direct` (Hermes's default): what's said is sent at once; `draft` leaves it to edit. */
    val submitDirect: Boolean = true,
    /** `voice.max_recording_seconds`, as milliseconds from 1 s to 10 min; null where it isn't set. */
    val maxRecordingMs: Long? = null,
) {
    companion object {
        private const val MAX_PHRASES = 16
        private const val MAX_PHRASE_CHARS = 64
        private const val MAX_RECORDING_S = 600.0

        /** From the whole `/api/config` document; Hermes's defaults where there's no `voice` section. */
        fun fromConfig(root: JsonObject?): VoiceGatewaySettings {
            val voice = root?.get("voice") as? JsonObject ?: return VoiceGatewaySettings()
            val mode = (voice["submit_mode"] as? JsonPrimitive)?.takeIf { it.isString }?.content?.trim()?.lowercase()
            val seconds = (voice["max_recording_seconds"] as? JsonPrimitive)?.takeUnless { it.isString }?.doubleOrNull
            return VoiceGatewaySettings(
                stopPhrases = stopPhrases(voice["stop_phrases"]),
                submitDirect = mode != "draft",
                maxRecordingMs = seconds?.takeIf { it > 0 }?.coerceIn(1.0, MAX_RECORDING_S)?.let { (it * 1000).toLong() },
            )
        }

        /** Like Hermes's `_load_voice_stop_phrases`: one string is one phrase, a list keeps its texts, else not set. */
        private fun stopPhrases(raw: Any?): List<String>? {
            val items = when (raw) {
                is JsonPrimitive -> if (raw.isString) listOf(raw) else return null
                is JsonArray -> raw.filterIsInstance<JsonPrimitive>()
                else -> return null
            }
            return items.mapNotNull { it.contentOrNull?.trim()?.takeIf { phrase -> phrase.isNotEmpty() } }
                .map { it.take(MAX_PHRASE_CHARS) }
                .take(MAX_PHRASES)
        }
    }
}

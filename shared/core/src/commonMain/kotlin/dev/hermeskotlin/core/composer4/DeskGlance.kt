package dev.hermeskotlin.core.composer4

import dev.hermeskotlin.core.connection.GatewayConnection
import dev.hermeskotlin.core.models.HiddenTurnRunner
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import org.koin.dsl.module
import kotlin.time.Clock

/*
 * The desk screen's glance (glance4, R4-3-4): the next calendar event and the unread mail count, from one read-only
 * prompt to Hermes that asks for a small JSON answer. It runs only while the desk screen shows, at most once per
 * [DESK_GLANCE_EVERY_MS], and only with Settings › Bedside mode › Hermes's glance on (off by default); the prompt is
 * shown there word for word. After Hermes-Voice's ambient glance (Cosmekaili-creator/Hermes-Voice, PolyForm
 * Noncommercial: reimplemented, no code copied) and meet_blob's night display (ArnauFauquer/meet_blob @0baee57, MIT).
 */

/** Round 4's composer4 and glance4 settings, this device's own. */
@Serializable
data class Composer4Settings(
    /** The desk screen asks Hermes for the next event and unread mail while it shows. Off: it runs a paid turn. */
    val deskGlance: Boolean = false,
    /** Plugging the phone in while Luna is in front opens the desk screen. Off by default. */
    val deskOnCharge: Boolean = false,
)

/** The prompt the glance sends, word for word (Settings shows it). Read-only: it asks for nothing to be changed. */
const val DESK_GLANCE_PROMPT: String =
    "This is Luna's desk screen asking for a quick glance. Only look things up: don't send, change, create or delete " +
        "anything. Find (1) my next calendar event in the next 24 hours and (2) how many unread emails I have. Answer " +
        "with only this JSON and nothing else: {\"next_event\": {\"title\": \"...\", \"start\": \"HH:MM\"} or null, " +
        "\"unread_mail\": a number or null}. Use null for anything you can't check."

/** At most one glance per this long: the desk screen shows what it has meanwhile. */
const val DESK_GLANCE_EVERY_MS: Long = 15 * 60 * 1000L

/** The glance as read: any part may be missing. */
data class DeskGlance(
    val eventTitle: String? = null,
    /** When it starts, as Hermes wrote it (\"09:30\", \"tomorrow 08:00\"). */
    val eventStart: String? = null,
    val unreadMail: Int? = null,
) {
    val isEmpty: Boolean get() = eventTitle == null && unreadMail == null
}

/**
 * Reads Hermes's answer defensively: the first `{…}` in it (Markdown fences and words around it allowed), `next_event`
 * as an object or a plain string, `unread_mail` as a number or digits. Null when nothing usable is in it.
 */
fun parseDeskGlance(answer: String?): DeskGlance? {
    val text = answer ?: return null
    val start = text.indexOf('{')
    val end = text.lastIndexOf('}')
    if (start < 0 || end <= start) return null
    val obj = runCatching { LENIENT.parseToJsonElement(text.substring(start, end + 1)) as? JsonObject }.getOrNull() ?: return null
    val event = obj["next_event"] ?: obj["nextEvent"] ?: obj["event"]
    var title: String? = null
    var at: String? = null
    when (event) {
        is JsonObject -> {
            title = event.str("title") ?: event.str("summary") ?: event.str("name")
            at = event.str("start") ?: event.str("time") ?: event.str("when")
        }
        is JsonPrimitive -> title = event.contentOrNull?.takeUnless { event is JsonNull }
        else -> Unit
    }
    val unread = (obj["unread_mail"] ?: obj["unreadMail"] ?: obj["unread"]).count()
    val glance = DeskGlance(title?.clean(TITLE_CHARS), at?.clean(TIME_CHARS), unread)
    return glance.takeUnless { it.isEmpty }
}

private fun JsonObject.str(key: String): String? = (this[key] as? JsonPrimitive)?.takeUnless { it is JsonNull }?.contentOrNull

private fun JsonElement?.count(): Int? {
    val p = this as? JsonPrimitive ?: return null
    if (p is JsonNull) return null
    return (p.intOrNull ?: p.contentOrNull?.trim()?.takeWhile { it.isDigit() }?.toIntOrNull())?.takeIf { it in 0..99_999 }
}

private fun String.clean(max: Int): String? = replace(Regex("\\s+"), " ").trim().take(max).takeIf { it.isNotEmpty() }

private val LENIENT = Json { isLenient = true; ignoreUnknownKeys = true }
private const val TITLE_CHARS = 80
private const val TIME_CHARS = 32

/** Where the glance stands: the last one read ([glance], [at]) and whether the last try failed. */
data class DeskGlanceState(val glance: DeskGlance? = null, val at: Long = 0, val tried: Long = 0, val failed: Boolean = false, val asking: Boolean = false)

/**
 * Keeps the glance for the desk screen, in memory only. [refresh] asks Hermes ([ask], a hidden turn in the app) only
 * when the last try is [DESK_GLANCE_EVERY_MS] old or more, failed or not, so a desk screen opened and closed again
 * costs at most one turn per quarter hour.
 */
class DeskGlanceCache(
    private val ask: suspend (String) -> String?,
    private val now: () -> Long = { Clock.System.now().toEpochMilliseconds() },
) {
    private val _state = MutableStateFlow(DeskGlanceState())
    val state: StateFlow<DeskGlanceState> = _state.asStateFlow()
    private val mutex = Mutex()

    /** Asks for a new glance if one is due; gives back what is kept afterwards. */
    suspend fun refresh(): DeskGlanceState = mutex.withLock {
        val kept = _state.value
        if (kept.tried > 0 && now() - kept.tried < DESK_GLANCE_EVERY_MS) return@withLock kept
        val tried = now()
        _state.value = kept.copy(asking = true, tried = tried)
        val read = try {
            parseDeskGlance(ask(DESK_GLANCE_PROMPT))
        } catch (e: kotlinx.coroutines.CancellationException) {
            _state.value = kept
            throw e
        } catch (_: Exception) {
            null
        }
        val next = if (read != null) DeskGlanceState(read, at = tried, tried = tried) else kept.copy(tried = tried, failed = true, asking = false)
        _state.value = next
        next
    }

    /** Forgets the glance: switched off, what it read goes too. */
    fun forget() {
        _state.value = DeskGlanceState()
    }
}

/** The glance's turn: hidden, on the launch profile's own model, its session deleted afterwards. */
private suspend fun askHermes(runner: HiddenTurnRunner, prompt: String): String? {
    val result = runner.run(profile = null, model = null, provider = null, prompt = prompt, timeoutMs = 90_000)
    return result.text.takeIf { result.status == "complete" && result.error == null && it.isNotBlank() }
}

/** composer4's core objects; listed in UiModule's sharedModules. */
val composer4CoreModule = module {
    single {
        val runner = HiddenTurnRunner(get<GatewayConnection>())
        DeskGlanceCache(ask = { prompt -> askHermes(runner, prompt) })
    }
}

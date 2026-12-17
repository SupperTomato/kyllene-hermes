package dev.hermeskotlin.core.voice

import dev.hermeskotlin.core.storage.KeyValueStore
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import kotlin.time.Instant

/*
 * The call kept in the chat (R3-10-1, R3-9-13). Hermes has no way to add words to a chat without a turn, so at hang-up
 * the call goes in as one marked message by a client-side convention (hermes-hq-android's VoiceChatRecord, GPL-3.0:
 * reimplemented from its description, no code taken): a marked first line, a note for Hermes, then who said what. The
 * chat draws it as one folded row. Separately, each call's span is kept on this device so the chat can frame the turns
 * it made with a thin line before and after (iris's voice_call_divider, Apache-2.0).
 */

/** A call's record as the chat holds it: how long it ran, when it started (epoch seconds), and what was said. */
data class LiveCallRecord(val durationMs: Long, val startedAt: Long, val lines: List<Pair<LiveFragment.Speaker, String>>)

private val RECORD_HEAD = Regex("""^\[Voice call · (\d+(?::\d\d){1,2}) · started (\S+)]""")
private const val RECORD_NOTE = "(For Hermes: this is what was said in a voice call in this chat that just ended, kept as a record. " +
    "Nothing needs doing; reply with just \"Noted.\")"
private const val RECORD_MAX_CHARS = 12_000

/** The marked message for a call that ran [durationMs] from [startedAt] (epoch seconds) with [fragments] said; null for none. */
fun liveCallRecordText(durationMs: Long, startedAt: Long, fragments: List<LiveFragment>): String? {
    val turns = mutableListOf<Pair<LiveFragment.Speaker, StringBuilder>>()
    for (fragment in fragments) {
        val last = turns.lastOrNull()
        if (last != null && last.first == fragment.speaker) last.second.append(fragment.text) else turns += fragment.speaker to StringBuilder(fragment.text)
    }
    val lines = turns.mapNotNull { (speaker, text) ->
        val line = text.toString().replace(Regex("""\s+"""), " ").trim()
        if (line.isEmpty()) null else "${if (speaker == LiveFragment.Speaker.User) "You" else "Voice"}: $line"
    }
    if (lines.none { it.startsWith("You: ") }) return null
    val head = "[Voice call · ${liveCallClock(durationMs)} · started ${Instant.fromEpochSeconds(startedAt)}]"
    val body = StringBuilder()
    // The newest words matter most to what comes next: the oldest go first when it's too long.
    for (line in lines.asReversed()) {
        if (body.length + line.length + 1 > RECORD_MAX_CHARS) {
            body.insert(0, "…\n")
            break
        }
        body.insert(0, line + "\n")
    }
    return "$head\n$RECORD_NOTE\n${body.toString().trimEnd()}"
}

/** [text] read as a call's record, or null when it isn't one. */
fun parseLiveCallRecord(text: String): LiveCallRecord? {
    val match = RECORD_HEAD.find(text) ?: return null
    val parts = match.groupValues[1].split(':').map { it.toLongOrNull() ?: return null }
    val seconds = parts.fold(0L) { total, part -> total * 60 + part }
    val started = runCatching { Instant.parse(match.groupValues[2]).epochSeconds }.getOrNull() ?: return null
    val lines = text.lineSequence().drop(1).mapNotNull { line ->
        when {
            line.startsWith("You: ") -> LiveFragment.Speaker.User to line.removePrefix("You: ")
            line.startsWith("Voice: ") -> LiveFragment.Speaker.Assistant to line.removePrefix("Voice: ")
            else -> null
        }
    }.toList()
    return LiveCallRecord(seconds * 1000, started, lines)
}

/** Whether [text] is a call's record. */
fun isLiveCallRecord(text: String): Boolean = RECORD_HEAD.containsMatchIn(text)

/** One call's span in time (epoch seconds), on this device. */
@Serializable
data class LiveCallSpan(val start: Long, val end: Long)

/** The spans of this device's calls, newest last; kept in [store] when there is one. */
object LiveCallSpans {
    private const val KEY = "live_calls3_spans"
    private const val MAX = 300
    private val json = Json { ignoreUnknownKeys = true }
    private val _spans = MutableStateFlow<List<LiveCallSpan>>(emptyList())
    val spans: StateFlow<List<LiveCallSpan>> = _spans.asStateFlow()
    private var store: KeyValueStore? = null

    /** Reads the kept spans from [store], which keeps them from now on. */
    suspend fun load(store: KeyValueStore) {
        this.store = store
        val kept = store.get(KEY)?.let { runCatching { json.decodeFromString(ListSerializer(LiveCallSpan.serializer()), it) }.getOrNull() }.orEmpty()
        _spans.update { (kept + it).distinct().takeLast(MAX) }
    }

    suspend fun add(span: LiveCallSpan) {
        if (span.end < span.start) return
        _spans.update { (it + span).takeLast(MAX) }
        store?.let { runCatching { it.put(KEY, json.encodeToString(ListSerializer(LiveCallSpan.serializer()), _spans.value)) } }
    }
}

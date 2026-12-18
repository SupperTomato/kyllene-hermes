package dev.hermeskotlin.core.phonetools4

import dev.hermeskotlin.core.phone.PhoneToolException
import dev.hermeskotlin.core.phone.access.PhoneAccessKept
import dev.hermeskotlin.core.storage.KeyValueStore
import io.ktor.util.date.getTimeMillis
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.first
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/**
 * The agent's board (round 4, phonetools4 [R4-1-18]): a few lines the agent writes with `phone_board` and a home-screen
 * (or cover-screen) widget shows, kept on the phone so the widget draws them while Luna is closed. Plain text only:
 * [AgentBoardText.plain] takes markup and links out and caps each line.
 */
@Serializable
data class AgentBoard(
    val title: String = "",
    val lines: List<String> = emptyList(),
    val updatedAtMillis: Long = 0,
    /** The agent (profile) that wrote it last, when the gateway said. */
    val profile: String? = null,
) {
    val isEmpty: Boolean get() = title.isBlank() && lines.isEmpty()
}

/** What the agent asked of the board. */
sealed interface AgentBoardRequest {
    /** Replaces the board: [title] (blank keeps none) and [lines]. */
    data class Set(val title: String, val lines: List<String>) : AgentBoardRequest

    /** Adds one line at the end; the oldest goes when the board is full. */
    data class Add(val line: String) : AgentBoardRequest

    data object Clear : AgentBoardRequest

    data object Get : AgentBoardRequest
}

/** The board's text rules: plain, one line each, capped. */
object AgentBoardText {
    const val MAX_LINES = 6
    const val MAX_LINE = 80
    const val MAX_TITLE = 40

    /** Read no further than this much of anything the agent sends, before cleaning. */
    private const val MAX_INPUT = 400

    private val IMAGE = Regex("""!\[([^\]\n]{0,200})]\([^)\n]{0,400}\)""")
    private val LINK = Regex("""\[([^\]\n]{0,200})]\([^)\n]{0,400}\)""")
    private val TAG = Regex("""</?[A-Za-z][^<>\n]{0,200}>""")
    private val EMPHASIS = Regex("""(\*+|__+|~~|`+)""")
    private val HEADING = Regex("""^\s{0,3}(#{1,6}|>+)\s+""")
    private val BULLET = Regex("""^\s{0,3}[-*+]\s+""")

    /**
     * [text] as the plain line the widget draws: markdown links and images become their words, HTML tags and
     * emphasis marks go, a list marker becomes a bullet, control and direction characters go, and it's cut to [max].
     */
    fun plain(text: String, max: Int = MAX_LINE): String {
        var t = PhoneCallRecord.clean(text.take(MAX_INPUT))
        t = IMAGE.replace(t) { it.groupValues[1] }
        t = LINK.replace(t) { it.groupValues[1] }
        t = TAG.replace(t, "")
        val bullet = BULLET.containsMatchIn(t)
        t = BULLET.replace(t, "")
        t = HEADING.replace(t, "")
        t = EMPHASIS.replace(t, "")
        t = t.replace(Regex(" {2,}"), " ").trim()
        if (bullet && t.isNotEmpty()) t = "• $t"
        return if (t.length > max) t.take(max - 1).trimEnd() + "…" else t
    }

    /** The agent's arguments as a request; a [PhoneToolException] says what's wrong with them. */
    fun parse(args: JsonObject): AgentBoardRequest {
        val action = args.string("action")?.lowercase()
        val lines = when (val raw = args["lines"]) {
            null, is JsonNull -> null
            is JsonArray -> raw.map { (it as? JsonPrimitive)?.takeIf { p -> p.isString }?.content ?: throw PhoneToolException("lines is a list of short texts.") }
            is JsonPrimitive -> if (raw.isString) raw.content.split('\n') else throw PhoneToolException("lines is a list of short texts.")
            else -> throw PhoneToolException("lines is a list of short texts.")
        }
        return when (action ?: if (lines != null || args["title"] != null) "set" else "get") {
            "set" -> {
                val list = lines.orEmpty().map { plain(it) }.filter { it.isNotEmpty() }
                if (list.size > MAX_LINES) throw PhoneToolException("The board holds at most $MAX_LINES lines.")
                val title = plain(args.string("title").orEmpty(), MAX_TITLE)
                if (list.isEmpty() && title.isEmpty()) throw PhoneToolException("Give a title or lines to show; action clear empties the board.")
                AgentBoardRequest.Set(title, list)
            }
            "add" -> {
                val line = plain(args.string("line") ?: lines?.singleOrNull().orEmpty())
                if (line.isEmpty()) throw PhoneToolException("Give the line to add.")
                AgentBoardRequest.Add(line)
            }
            "clear" -> AgentBoardRequest.Clear
            "get" -> AgentBoardRequest.Get
            else -> throw PhoneToolException("action is set, add, clear or get.")
        }
    }

    private fun JsonObject.string(name: String): String? = (this[name] as? JsonPrimitive)?.takeIf { it.isString }?.content
}

/**
 * The board, kept in the encrypted store on the phone (never sent anywhere but back to the agent that asks for it),
 * for the widget to draw while Luna is closed.
 */
class AgentBoardStore(store: KeyValueStore, scope: CoroutineScope, private val now: () -> Long = ::getTimeMillis) :
    PhoneAccessKept<AgentBoard>(store, scope, "phonetools4.board.v1", AgentBoard.serializer(), AgentBoard()) {

    /** The board once the stored copy has been read: a widget woken with Luna closed waits for it. */
    suspend fun board(): AgentBoard {
        loaded.first { it }
        return value.value
    }

    /** Does [request] for the agent [profile] and returns the board as it is now. */
    suspend fun apply(request: AgentBoardRequest, profile: String?): AgentBoard {
        loaded.first { it }
        val who = profile?.takeIf { it.isNotBlank() }
        return when (request) {
            AgentBoardRequest.Get -> value.value
            AgentBoardRequest.Clear -> update { AgentBoard() }
            is AgentBoardRequest.Set -> update { AgentBoard(request.title, request.lines.take(AgentBoardText.MAX_LINES), now(), who) }
            is AgentBoardRequest.Add -> update {
                it.copy(lines = (it.lines + request.line).takeLast(AgentBoardText.MAX_LINES), updatedAtMillis = now(), profile = who ?: it.profile)
            }
        }
    }

    /** The user cleared it in Settings. */
    fun clear() {
        update { AgentBoard() }
    }
}

/** What the agent reads back: the board, and whether a widget shows it. */
fun AgentBoard.toJson(widgetPlaced: Boolean?): JsonObject = buildJsonObject {
    put("title", title)
    put("lines", JsonArray(lines.map(::JsonPrimitive)))
    if (updatedAtMillis > 0) put("updated_at_ms", updatedAtMillis)
    widgetPlaced?.let { put("widget_placed", it) }
    put(
        "note",
        when {
            widgetPlaced == false -> "Saved on the phone; the user hasn't placed the Hermes board widget yet."
            isEmpty -> "The board is empty."
            else -> "Shown on the Hermes board widget as plain text."
        },
    )
}

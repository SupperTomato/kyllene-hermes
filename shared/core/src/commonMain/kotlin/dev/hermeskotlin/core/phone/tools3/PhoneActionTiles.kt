package dev.hermeskotlin.core.phone.tools3

/**
 * One phone action the agent proposed in its reply, as `⟦kyllene:do|kind|arg|arg…⟧` (keryx's `⟦keryx:do|…⟧` is read
 * too). It shows as a tile under the reply and runs only on the user's tap: the tap is the consent, nothing runs by
 * itself or twice. Every kind goes through a plain system intent; a marker that doesn't check out stays as literal text,
 * so the user can see what was asked and that nothing ran. Ported from keryx's PhoneAction (CocaKova/keryx, MIT).
 */
data class PhoneActionTile(val kind: Kind, val args: List<String>) {

    enum class Kind(val token: String, val minArgs: Int, val maxArgs: Int) {
        Url("url", 1, 1),
        Dial("dial", 1, 1),
        Sms("sms", 1, 2),
        Email("email", 1, 3),
        Calendar("calendar", 1, 4),
        Alarm("alarm", 1, 2),
        Timer("timer", 1, 2),
        Navigate("navigate", 1, 1),
        Search("search", 1, 1),
        Play("play", 1, 1),
        Open("open", 1, 1),
        Copy("copy", 1, 1),
        Torch("torch", 1, 1),
        Share("share", 1, 1),
        ;

        companion object {
            fun of(token: String): Kind? = entries.firstOrNull { it.token == token.trim().lowercase() }
        }
    }

    val primary: String get() = args.first()

    fun arg(i: Int): String? = args.getOrNull(i)?.takeIf { it.isNotBlank() }

    companion object {
        /** `kind|arg|arg` → a tile, or null when it isn't one (an unknown kind, wrong arguments, a time like 25:99). */
        fun parse(inner: String): PhoneActionTile? {
            val fields = inner.split('|').map { it.trim() }
            val kind = Kind.of(fields.firstOrNull() ?: return null) ?: return null
            val args = fields.drop(1).dropLastWhile { it.isEmpty() }
            if (args.size < kind.minArgs || args.size > kind.maxArgs || args.first().isEmpty()) return null
            if (args.any { it.length > MAX_ARG }) return null
            val ok = when (kind) {
                Kind.Url -> URL.matches(args[0])
                Kind.Dial -> PHONE.matches(args[0])
                Kind.Sms -> PHONE.matches(args[0])
                Kind.Email -> EMAIL.matches(args[0])
                Kind.Alarm -> clockOf(args[0]) != null
                Kind.Timer -> (timerSeconds(args[0]) ?: 0) > 0
                Kind.Torch -> args[0].lowercase() in setOf("on", "off")
                Kind.Calendar -> (args.size < 2 || args[1].isEmpty() || isoLike(args[1])) && (args.size < 3 || args[2].isEmpty() || isoLike(args[2]))
                else -> true
            }
            return if (ok) PhoneActionTile(kind, args) else null
        }

        /** `HH:MM` (24 h) → hour to minute, or null. */
        fun clockOf(s: String): Pair<Int, Int>? {
            val m = Regex("""^(\d{1,2}):(\d{2})$""").find(s.trim()) ?: return null
            val h = m.groupValues[1].toInt()
            val min = m.groupValues[2].toInt()
            return if (h in 0..23 && min in 0..59) h to min else null
        }

        /** `90`, `90s`, `10m`, `1h`, `1h30m`, `1:30` (m:ss) → seconds up to a day, or null. */
        fun timerSeconds(s: String): Int? {
            val t = s.trim().lowercase()
            t.toIntOrNull()?.let { return it.takeIf { v -> v in 1..MAX_TIMER } }
            Regex("""^(\d{1,3}):(\d{2})$""").find(t)?.let { m ->
                return (m.groupValues[1].toInt() * 60 + m.groupValues[2].toInt()).takeIf { it in 1..MAX_TIMER }
            }
            val m = Regex("""^(?:(\d{1,5})h)?\s*(?:(\d{1,5})m)?\s*(?:(\d{1,6})s)?$""").find(t) ?: return null
            if (m.groupValues.drop(1).all { it.isEmpty() }) return null
            val total = m.groupValues.drop(1).zip(listOf(3600L, 60L, 1L)).sumOf { (d, k) -> (d.toLongOrNull() ?: 0L) * k }
            return total.takeIf { it in 1..MAX_TIMER.toLong() }?.toInt()
        }

        /** A date-time the calendar takes: `2026-09-04T18:30`, seconds and an offset optional; or a date. */
        fun isoLike(s: String): Boolean = ISO.matches(s.trim())

        const val MAX_TIMER = 86_400
        private const val MAX_ARG = 1_000
        private val URL = Regex("""^https?://[^\s]+$""")
        private val PHONE = Regex("""^\+?[0-9][0-9 ()./-]{1,24}$""")
        private val EMAIL = Regex("""^[^\s@]+@[^\s@]+\.[^\s@]+$""")
        private val ISO = Regex("""^\d{4}-\d{2}-\d{2}(?:[T ]\d{2}:\d{2}(?::\d{2})?(?:Z|[+-]\d{2}:?\d{2})?)?$""")
    }
}

/** The text of a reply with its phone-action markers taken out, and the tiles they make. */
data class PhoneActionTilesFound(val text: String, val tiles: List<PhoneActionTile>)

object PhoneActionTiles {
    /** Kyllene's own marker and keryx's, so a skill written for either works. */
    private val MARKER = Regex("""⟦(?:kyllene|keryx):do\|([^⟧\n]{1,1200})⟧""")
    private val FENCE = Regex("""^\s*(```|~~~)""")

    /** At most this many tiles under one reply. */
    const val MAX = 4

    /**
     * The valid markers of [text] (outside code blocks, the first [MAX]) taken out as tiles; everything else stays as
     * it is, a marker that didn't check out included. A marker at the end of a line takes the space before it too.
     */
    fun find(text: String): PhoneActionTilesFound {
        if ("⟦" !in text) return PhoneActionTilesFound(text, emptyList())
        val tiles = mutableListOf<PhoneActionTile>()
        var inFence = false
        val out = text.split('\n').map { line ->
            if (FENCE.containsMatchIn(line)) {
                inFence = !inFence
                return@map line
            }
            if (inFence || "⟦" !in line) return@map line
            val replaced = MARKER.replace(line) { m ->
                val tile = if (tiles.size < MAX) PhoneActionTile.parse(m.groupValues[1]) else null
                if (tile == null) m.value else {
                    tiles += tile
                    ""
                }
            }
            if (replaced != line) replaced.trimEnd() else line
        }
        // Lines that held only markers go, so the reply doesn't end in blank space.
        val joined = out.joinToString("\n").replace(Regex("\n{3,}"), "\n\n").trimEnd()
        return PhoneActionTilesFound(if (tiles.isEmpty()) text else joined, tiles)
    }
}

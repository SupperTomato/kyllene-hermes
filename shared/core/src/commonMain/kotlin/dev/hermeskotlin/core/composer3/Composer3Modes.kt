package dev.hermeskotlin.core.composer3

/**
 * What a message goes out as under a [Composer3Mode]: [text] to the gateway, [display] on its bubble (null: [text]),
 * and whether it is a [command] (Plan's `/plan`). After MediumThor/hermes-native-gui's chatModes.ts (MIT): Plan is
 * Hermes's `/plan`, Ask wraps the prompt in a read-only instruction. A command typed in any mode goes as typed.
 */
data class Composer3Outgoing(val text: String, val display: String? = null, val command: Boolean = false)

const val COMPOSER3_ASK_INSTRUCTION =
    "You are in Ask mode. Answer using read-only context and lookup tools when helpful. " +
        "Do not edit files, run mutating shell commands, commit, push, or take external actions. " +
        "If the user wants implementation work, tell them to switch to Agent mode."

/** Plan with files attached can't go as `/plan` (a command carries no files), so it asks for the plan in words. */
const val COMPOSER3_PLAN_INSTRUCTION =
    "You are in Plan mode. Write a step-by-step plan as Markdown in .hermes/plans/ and summarize it here. " +
        "Read what you need, but do not change files, run mutating commands or take external actions."

fun composer3Outgoing(text: String, mode: Composer3Mode, withAttachments: Boolean): Composer3Outgoing {
    val trimmed = text.trim()
    if (trimmed.isEmpty() || mode == Composer3Mode.Agent || (trimmed.startsWith("/") && !withAttachments)) return Composer3Outgoing(text)
    return when (mode) {
        Composer3Mode.Agent -> Composer3Outgoing(text)
        Composer3Mode.Plan ->
            if (!withAttachments) Composer3Outgoing("/plan $trimmed", command = true)
            else Composer3Outgoing("$COMPOSER3_PLAN_INSTRUCTION\n\n$trimmed", display = trimmed)
        Composer3Mode.Ask -> Composer3Outgoing("$COMPOSER3_ASK_INSTRUCTION\n\n$trimmed", display = trimmed)
    }
}

/**
 * The `/` list ranked by use: [rows] searched for something keep their order but the most used come first; the bare
 * `/` list gets the [top] most used (used at least once) moved to a [mostUsedGroup] section at its head, so its
 * other sections stay as the gateway groups them. [key] names a row's command, [uses] counts it.
 */
fun <T> composer3RankByUse(
    rows: List<T>,
    bare: Boolean,
    uses: (T) -> Int,
    regroup: (T) -> T,
    top: Int = 5,
): List<T> {
    if (rows.isEmpty()) return rows
    if (!bare) return rows.withIndex().sortedWith(compareByDescending<IndexedValue<T>> { uses(it.value) }.thenBy { it.index }).map { it.value }
    val used = rows.withIndex().filter { uses(it.value) > 0 }
        .sortedWith(compareByDescending<IndexedValue<T>> { uses(it.value) }.thenBy { it.index }).take(top)
    if (used.isEmpty()) return rows
    val moved = used.map { it.index }.toSet()
    return used.map { regroup(it.value) } + rows.filterIndexed { i, _ -> i !in moved }
}

/**
 * Whether [text] asks what an earlier prompt in [earlier] did (the same words, near enough), so a watcher may suit it
 * better than asking again. Short texts and commands never count.
 */
fun composer3RepeatsAsk(text: String, earlier: List<String>): Boolean {
    val words = significantWords(text)
    if (text.trim().startsWith("/") || words.size < 3) return false
    return earlier.any { prior ->
        val other = significantWords(prior)
        if (other.size < 3) return@any false
        val shared = words.intersect(other).size.toDouble()
        shared / (words.union(other).size) >= 0.8
    }
}

private fun significantWords(text: String): Set<String> =
    normalizePhrase(text).split(' ').filter { it.length > 2 }.toSet()

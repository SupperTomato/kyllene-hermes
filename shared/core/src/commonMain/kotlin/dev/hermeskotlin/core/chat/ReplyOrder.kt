package dev.hermeskotlin.core.chat

/**
 * Where a tool call sits in its reply: how much of the reply's text and reasoning had been written when the call
 * started. A turn is a loop (think, say something, run calls, think again), and these anchors keep that loop's shape
 * without a second copy of the text: [ChatMessage.Assistant.text], `reasoning` and `tools` say what the reply holds,
 * the anchors say in which order. [textTail] is the end of the text before the call, so a reply whose text was later
 * rewritten (the gateway's final copy differing from what streamed) is noticed rather than cut in the wrong place.
 */
data class ToolAnchor(val id: String, val textAt: Int, val reasoningAt: Int, val textTail: String = "")

/** One block of a reply in the order the model made it: what it thought, what it said, or a run of calls. */
sealed interface ReplyBlock {
    /** [start] is where it begins in the reply's reasoning, to find how long it took ([thoughtSeconds]). */
    data class Reasoning(val text: String, val start: Int = 0) : ReplyBlock

    data class Text(val text: String) : ReplyBlock

    /** Calls with nothing said or thought between them: one pill, as the loop ran them. */
    data class Tools(val tools: List<ToolActivity>) : ReplyBlock
}

/** [this] reply with the call [id] anchored where the reply stands now; a call already anchored keeps its place. */
fun ChatMessage.Assistant.withToolAnchor(id: String): ChatMessage.Assistant =
    if (toolAnchors.any { it.id == id }) this
    else copy(toolAnchors = toolAnchors + ToolAnchor(id, text.length, reasoning.length, text.takeLast(ANCHOR_TAIL)))

/** [ids] anchored at the end of what the reply holds now (a stored step's calls, which come after its words). */
fun ChatMessage.Assistant.withToolAnchors(ids: List<String>): ChatMessage.Assistant = ids.fold(this) { reply, id -> reply.withToolAnchor(id) }

/**
 * The anchors still true once the reply's text went from [before] to [after]: all of them when [after] keeps the text
 * before every call (the final response filled in after the last one), none when it was rewritten before a call (the
 * reply then shows as it always did, never cut in the wrong place).
 */
fun List<ToolAnchor>.keptAcross(before: String, after: String): List<ToolAnchor> = when {
    isEmpty() || before == after -> this
    all { it.textAt <= before.length && it.textAt <= after.length && after.regionMatches(0, before, 0, it.textAt) } -> this
    else -> emptyList()
}

/**
 * The anchors of a reply whose text was [from], moved onto [to], which carries the same words with different spacing
 * (stored steps are joined with blank lines, the stream runs them together). An anchor that can't be placed is dropped.
 */
fun List<ToolAnchor>.movedOnto(from: String, to: String): List<ToolAnchor> = mapNotNull { anchor ->
    if (anchor.textAt > from.length) return@mapNotNull null
    val words = from.substring(0, anchor.textAt).count { !it.isWhitespace() }
    var seen = 0
    var at = 0
    while (at < to.length && seen < words) {
        if (!to[at].isWhitespace()) seen++
        at++
    }
    if (seen < words) null else anchor.copy(textAt = at, textTail = to.substring(0, at).takeLast(ANCHOR_TAIL))
}

/**
 * The reply's blocks in the order it made them, or null when it has no anchors (a reply from before they existed, a
 * preview) or they no longer fit its text: the caller then shows reasoning, calls and text as before. Calls with no
 * anchor of their own (folded in from elsewhere) join the last run of calls, so nothing is lost.
 */
fun ChatMessage.Assistant.replyBlocks(): List<ReplyBlock>? {
    if (toolAnchors.isEmpty() || tools.isEmpty()) return null
    val byId = tools.associateBy { it.id }
    // Folded from two copies (saved steps and the live stream), they may be listed out of order: by place, then as listed.
    val anchors = toolAnchors.filter { it.id in byId }.distinctBy { it.id }.sortedBy { it.textAt }
    if (anchors.isEmpty()) return null
    // Every anchor must still sit on the text it was taken from, in order.
    var lastText = 0
    var lastReasoning = 0
    for (anchor in anchors) {
        if (anchor.textAt < lastText || anchor.textAt > text.length) return null
        if (anchor.reasoningAt < 0 || anchor.reasoningAt > reasoning.length) return null
        if (!text.regionMatches(anchor.textAt - anchor.textTail.length, anchor.textTail, 0, anchor.textTail.length)) return null
        lastText = anchor.textAt
        lastReasoning = maxOf(lastReasoning, anchor.reasoningAt)
    }
    val blocks = mutableListOf<ReplyBlock>()
    var textFrom = 0
    var reasoningFrom = 0
    fun words(textTo: Int, reasoningTo: Int) {
        if (reasoningTo > reasoningFrom) {
            reasoning.substring(reasoningFrom, reasoningTo).takeIf { it.isNotBlank() }?.let { blocks += ReplyBlock.Reasoning(it, reasoningFrom) }
            reasoningFrom = reasoningTo
        }
        if (textTo > textFrom) {
            text.substring(textFrom, textTo).takeIf { it.isNotBlank() }?.let { blocks += ReplyBlock.Text(it) }
            textFrom = textTo
        }
    }
    for (anchor in anchors) {
        words(anchor.textAt, anchor.reasoningAt)
        val tool = byId.getValue(anchor.id)
        val last = blocks.lastOrNull()
        if (last is ReplyBlock.Tools) blocks[blocks.lastIndex] = ReplyBlock.Tools(last.tools + tool) else blocks += ReplyBlock.Tools(listOf(tool))
    }
    val placed = anchors.map { it.id }.toSet()
    val loose = tools.filter { it.id !in placed }
    if (loose.isNotEmpty()) {
        val at = blocks.indexOfLast { it is ReplyBlock.Tools }
        val run = blocks[at] as ReplyBlock.Tools
        blocks[at] = ReplyBlock.Tools(run.tools + loose)
    }
    words(text.length, reasoning.length)
    return blocks
}

/**
 * Whether [this] order says more than the usual shape (reasoning, then calls, then text): something said before a
 * call, or thoughts and words between runs of calls.
 */
fun List<ReplyBlock>.interleaved(): Boolean {
    val lastCalls = indexOfLast { it is ReplyBlock.Tools }
    if (lastCalls < 0) return false
    return subList(0, lastCalls).any { it is ReplyBlock.Text } || count { it is ReplyBlock.Tools } > 1
}

/** How much of the text before a call an anchor keeps, to notice the text being rewritten under it. */
private const val ANCHOR_TAIL = 12

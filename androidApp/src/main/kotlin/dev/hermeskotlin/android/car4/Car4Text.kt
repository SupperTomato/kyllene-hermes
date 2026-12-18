package dev.hermeskotlin.android.car4

import dev.hermeskotlin.core.voice.readAloudText

/** Text made for the car: short, and never Markdown read out symbol by symbol. */
object Car4Text {
    /** About 30 seconds of speech: past it a reply is cut at a sentence's end and the rest left in the chat. */
    const val SPOKEN_CHARS = 500

    /** The most of one message shown in the car; the host shortens it further while driving. */
    const val SHOWN_CHARS = 600

    /** A title in a car list. */
    const val TITLE_CHARS = 60

    /**
     * What the car says of [reply]: its words as Read aloud says them, cut after the last sentence that fits in [max]
     * characters, then [moreInChat] ("The full reply is in the chat on your phone."). Empty when there's nothing to say.
     */
    fun spoken(reply: String, moreInChat: String, max: Int = SPOKEN_CHARS): String {
        val all = readAloudText(reply)
        if (all.length <= max) return all
        return cut(all, max) + " " + moreInChat
    }

    /** [text] cut to at most [max] characters: after a sentence's end when one is in the second half, else at a space. */
    fun cut(text: String, max: Int): String {
        if (text.length <= max) return text
        val head = text.substring(0, max)
        val sentence = SENTENCE_END.findAll(head).lastOrNull()?.range?.first?.plus(1)
        if (sentence != null && sentence >= max / 2) return head.substring(0, sentence).trim()
        val space = head.lastIndexOf(' ')
        return (if (space >= max / 2) head.substring(0, space) else head).trimEnd() + "…"
    }

    /** A message as the car shows it: Markdown dropped, cut to [SHOWN_CHARS]. Null when nothing is left to show. */
    fun shown(text: String): String? = readAloudText(text).ifBlank { text.trim() }.takeIf { it.isNotBlank() }?.let { cut(it, SHOWN_CHARS) }

    /** A chat's or job's title for a car list. */
    fun title(text: String, fallback: String): String = text.trim().ifBlank { fallback }.let { cut(it, TITLE_CHARS) }

    private val SENTENCE_END = Regex("""[.!?。！？](?=\s|$)""")
}

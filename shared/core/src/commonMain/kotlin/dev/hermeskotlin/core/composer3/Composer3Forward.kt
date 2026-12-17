package dev.hermeskotlin.core.composer3

/** How much of a forwarded message goes into the other chat's draft. */
const val COMPOSER3_FORWARD_MAX = 6_000

/**
 * A message forwarded into another chat's composer: a Markdown quote of [text] under a line naming where it came from
 * ([header], already in the user's language), then a blank line for the user's own words. Nothing is sent: it lands
 * as a draft (p697/clawket's forwarding, behaviour only). A word joiner after each `@` keeps the gateway from expanding
 * a quoted `@file:` reference the user never meant to send.
 */
fun composer3ForwardText(header: String, text: String): String {
    val body = text.trim().let { if (it.length > COMPOSER3_FORWARD_MAX) it.take(COMPOSER3_FORWARD_MAX).trimEnd() + " …" else it }
        .replace("@", "@\u2060")
    val quoted = body.lines().joinToString("\n") { if (it.isBlank()) ">" else "> $it" }
    return "> $header\n>\n$quoted\n\n"
}

/** [draft] (what the other chat had typed) with [forwarded] after it. */
fun composer3JoinDraft(draft: String?, forwarded: String): String =
    listOfNotNull(draft?.trimEnd()?.takeIf { it.isNotEmpty() }, forwarded).joinToString("\n\n")

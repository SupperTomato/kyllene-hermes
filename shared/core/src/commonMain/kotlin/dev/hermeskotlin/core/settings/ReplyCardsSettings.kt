package dev.hermeskotlin.core.settings

import kotlinx.serialization.Serializable

/**
 * Cards and widgets inside replies (round 3, reply-cards), kept together in [AppSettings.replyCards]. Everything here
 * is drawn from the reply's own text: nothing is fetched or run to draw it, and anything that loads (an HTML page, a
 * React component, a video) does so only on a tap. What sends or asks the gateway something is off until turned on.
 */
@Serializable
data class ReplyCardsSettings(
    /** Offered answers (a short numbered list, bullets and a question, a yes/no question) as buttons under the last reply. A tap sends one. */
    val replyChoices: Boolean = true,
    /** Mermaid diagrams, charts, timelines, progress bars, swatches, cards, file trees and HTML/SVG/React artifacts drawn in replies. */
    val drawnFences: Boolean = true,
    /** Video links in a reply as cards that play on a tap. */
    val videoCards: Boolean = true,
    /** Under a reply that wrote or patched files: which files it changed, with their counts. */
    val filesChanged: Boolean = true,
    /** The recalled `<memory-context>` an external memory provider put in a prompt, folded under the user's bubble instead of shown in it. */
    val foldMemoryContext: Boolean = true,
    /** A coding chat's pull request as a card, read through the gateway while the chat is open (needs the gateway's PR plugin). */
    val pullRequestCard: Boolean = false,
    /** A Task flow button under the newest reply that ran two or more tools, opening its steps as a graph. */
    val taskFlow: Boolean = true,
)

package dev.hermeskotlin.ui.replycards

import dev.hermeskotlin.designsystem.components.ReplyFenceRenderer

/**
 * Round 4's drawn blocks (replies4), after reply-cards' own and before the reply renderer's defaults: evidence cards
 * (```source-card, ```quote-…), and the reply formats the user designed with the agent (```luna-format, and the
 * agent's ```luna-format-draft). Each claims only its own languages, parses guarded, and leaves a block it can't read
 * as code.
 */
internal val Replies4FenceRenderers: List<ReplyFenceRenderer> = listOf(
    EvidenceFenceRenderer,
    ReplyFormatFenceRenderer,
    ReplyFormatDraftRenderer,
)

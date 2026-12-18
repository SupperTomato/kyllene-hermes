package dev.hermeskotlin.ui.replycards

import androidx.compose.ui.unit.dp

/*
 * One spacing scale for the cards a reply draws (ui fences and OpenUI alike), so the two read as one family: the
 * frame's inset, the gap between a card's top-level blocks, and the gap inside a panel.
 */

/** The inset of a card's body and header from its frame. */
internal val ReplyCardPadding = 12.dp

/** Between a card's top-level blocks: heading, stats, table, progress, form. */
internal val ReplyCardGap = 12.dp

/** Between the lines inside one block or panel. */
internal val ReplyCardInnerGap = 8.dp

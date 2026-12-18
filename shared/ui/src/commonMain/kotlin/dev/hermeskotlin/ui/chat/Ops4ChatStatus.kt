package dev.hermeskotlin.ui.chat

import androidx.compose.runtime.Composable
import dev.hermeskotlin.core.chat.ChatState

/**
 * Round 4's status items over a chat, one line in ChatScreen's top column: the scheduled jobs the chat made
 * (Ops4ChatJobsChip.kt) and, while a reply runs, its step count (Ops4IterationMeter.kt). No wrapper of its own: each
 * emits a node only when it has something to show, so the column's spacing is untouched otherwise.
 */
@Composable
internal fun Ops4ChatStatus(state: ChatState) {
    Ops4IterationMeter(state)
    Ops4ChatJobsChip(state)
}

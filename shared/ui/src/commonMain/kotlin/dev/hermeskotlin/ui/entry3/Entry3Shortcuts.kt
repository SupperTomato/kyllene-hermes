package dev.hermeskotlin.ui.entry3

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import dev.hermeskotlin.core.sessions.SessionSummary
import dev.hermeskotlin.ui.sessions.SessionsUiState
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import org.koin.mp.KoinPlatform

/**
 * Where the pinned and recent chats go as launcher and direct-share shortcuts (R3-4-11, R3-15-13): the Android app's
 * publisher, which also clears them under App lock or with the switch off. Null elsewhere.
 */
interface Entry3ShortcutPublisher {
    fun publishChats(chats: List<SessionSummary>, gateway: String, profile: String?)
}

/**
 * Follows the chat list as the sidebar has it and hands it to the publisher a moment after it settles, only when a
 * chat's id, title or pin changed (not on every status poll), so the launcher isn't asked again and again.
 */
@OptIn(FlowPreview::class)
@Composable
fun Entry3ChatShortcutsEffect(state: StateFlow<SessionsUiState>, gateway: String, profile: String?) {
    val publisher = remember { runCatching { KoinPlatform.getKoinOrNull()?.getOrNull<Entry3ShortcutPublisher>() }.getOrNull() } ?: return
    LaunchedEffect(state, gateway, profile) {
        state.map { it.sessions }
            .distinctUntilChanged { a, b -> a.map { Triple(it.id, it.title, it.pinned) } == b.map { Triple(it.id, it.title, it.pinned) } }
            .debounce(SETTLE_MS)
            .collect { publisher.publishChats(it, gateway, profile) }
    }
}

private const val SETTLE_MS = 2_000L

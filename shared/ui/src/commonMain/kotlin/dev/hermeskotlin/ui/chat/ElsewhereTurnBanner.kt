package dev.hermeskotlin.ui.chat

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import com.composeunstyled.Text
import com.composeunstyled.theme.Theme
import dev.hermeskotlin.core.chat.ChatHost
import dev.hermeskotlin.core.sessions.ElsewhereTurn
import dev.hermeskotlin.core.sessions.ElsewhereTurns
import dev.hermeskotlin.core.sessions.SessionActivityApi
import dev.hermeskotlin.designsystem.*
import dev.hermeskotlin.designsystem.components.*
import dev.hermeskotlin.ui.resources.*
import org.jetbrains.compose.resources.stringResource
import org.koin.mp.KoinPlatform

/**
 * Over the composer while the open chat has a turn running in another Hermes process (Hermes Desktop's own backend,
 * the terminal): this gateway reports the chat idle then, and its socket hears nothing of that turn. The line says what
 * the turn is doing, as the shared session store has it, and that it is stopped from there; the transcript is read again
 * as it grows and when the turn ends. Nothing without the app's chat host (a preview).
 */
@Composable
internal fun ElsewhereTurnBanner() {
    val sources = remember {
        runCatching {
            val koin = KoinPlatform.getKoinOrNull()
            koin?.getOrNull<ChatHost>() to koin?.getOrNull<SessionActivityApi>()
        }.getOrNull()
    }
    val host = sources?.first ?: return
    val api = sources.second ?: return
    val turns = remember(api) { ElsewhereTurns(api) }
    val session by host.session.collectAsState()
    val chat = session ?: return
    val state by chat.state.collectAsState()
    val storedId = state.storedSessionId ?: return
    val runningHere by rememberUpdatedState(state.running)
    var turn by remember(chat, storedId) { mutableStateOf<ElsewhereTurn?>(null) }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(chat, storedId) {
        // Only while the chat is in sight: nothing is polled with the app away.
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            var previous: ElsewhereTurn? = null
            turns.follow(chat.gateway, storedId, chat.profile) { runningHere }.collect { now ->
                // The other turn wrote more, or ended: show the transcript as it stands.
                if (previous != null && (now == null || now.messageCount != previous?.messageCount)) chat.reloadStoredHistory()
                previous = now
                turn = now
            }
        }
    }
    val shown = turn?.takeIf { !state.running } ?: return
    val shape = RoundedCornerShape(12.dp)
    Row(
        Modifier
            .padding(horizontal = 16.dp, vertical = 4.dp)
            .fillMaxWidth()
            .background(Theme[colors][accentSoft], shape)
            .padding(horizontal = 12.dp, vertical = 8.dp)
            .semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite },
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Spinner(Modifier.size(14.dp), color = Theme[colors][accentText])
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                stringResource(Res.string.port2_elsewhere_running, shown.description),
                style = Theme[typography][bodySmall],
                color = Theme[colors][text],
                maxLines = 2,
            )
            Text(
                stringResource(Res.string.port2_elsewhere_stop_there),
                style = Theme[typography][caption],
                color = Theme[colors][textSecondary],
            )
        }
    }
}


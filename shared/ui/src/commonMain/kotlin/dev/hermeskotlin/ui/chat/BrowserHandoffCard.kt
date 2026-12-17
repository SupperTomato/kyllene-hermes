package dev.hermeskotlin.ui.chat

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.composeunstyled.Text
import com.composeunstyled.theme.Theme
import dev.hermeskotlin.core.chat.ChatMessage
import dev.hermeskotlin.core.chat.ChatState
import dev.hermeskotlin.core.network.ApiResult
import dev.hermeskotlin.core.roomsbots.BrowserHandoff
import dev.hermeskotlin.core.roomsbots.BrowserHandoffApi
import dev.hermeskotlin.designsystem.*
import dev.hermeskotlin.designsystem.components.*
import dev.hermeskotlin.ui.proactive.LocalProactiveChat
import dev.hermeskotlin.ui.resources.*
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.stringResource
import org.koin.mp.KoinPlatform

/** Whether [state]'s turn is in a `browser_handoff` call right now: the bot waits for the user in its browser. */
internal fun browserHandoffWaiting(state: ChatState): Boolean =
    state.messages.any { message -> (message as? ChatMessage.Assistant)?.tools?.any { it.running && it.name == BrowserHandoffApi.TOOL } == true }

/**
 * The bot handed its browser to the user (`browser_handoff`): a card over the chat with its reason, Done (the bot
 * carries on) and Cancel. Read from the gateway's hermes-mobile plugin only while the call is running and the chat
 * is on screen; without the plugin there is no such call and nothing shows.
 */
@Composable
internal fun BrowserHandoffCard(state: ChatState) {
    val chat = LocalProactiveChat.current ?: return
    val api = remember { runCatching { KoinPlatform.getKoinOrNull()?.getOrNull<BrowserHandoffApi>() }.getOrNull() } ?: return
    val waiting = browserHandoffWaiting(state)
    var handoffs by remember(chat.sessionId) { mutableStateOf<List<BrowserHandoff>>(emptyList()) }
    var finished by remember(chat.sessionId) { mutableStateOf<Set<String>>(emptySet()) }
    var problem by remember(chat.sessionId) { mutableStateOf<String?>(null) }
    val ids = listOfNotNull(state.storedSessionId, state.runtimeSessionId)
    LaunchedEffect(waiting, ids) {
        if (!waiting) { handoffs = emptyList(); return@LaunchedEffect }
        while (true) {
            (api.open(chat.gateway, ids) as? ApiResult.Success)?.let { handoffs = it.value }
            delay(POLL_MS)
        }
    }
    val scope = rememberCoroutineScope()
    val shown = handoffs.filter { it.id !in finished }
    if (shown.isEmpty()) return
    val failed = stringResource(Res.string.handoff_failed)
    Column(Modifier.widthIn(max = 480.dp).padding(horizontal = 12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        shown.forEach { handoff ->
            Surface(elevated = true) {
                Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(stringResource(Res.string.handoff_title), style = Theme[typography][bodySmall], color = Theme[colors][warning])
                    if (handoff.reason.isNotBlank()) Text(handoff.reason, style = Theme[typography][body], color = Theme[colors][text])
                    Text(stringResource(Res.string.handoff_detail), style = Theme[typography][caption], color = Theme[colors][textSecondary])
                    problem?.let { Text(it, style = Theme[typography][caption], color = Theme[colors][danger]) }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        fun finish(done: Boolean) = scope.launch {
                            when (val result = api.finish(chat.gateway, handoff.id, done)) {
                                is ApiResult.Success -> { finished = finished + handoff.id; problem = null }
                                is ApiResult.Failed -> problem = "$failed ${result.message}".trim()
                                else -> problem = failed
                            }
                        }
                        Button(stringResource(Res.string.handoff_cancel), onClick = { finish(false) }, variant = ButtonVariant.Ghost, size = ButtonSize.Small)
                        Button(stringResource(Res.string.handoff_done), onClick = { finish(true) }, variant = ButtonVariant.Primary, size = ButtonSize.Small)
                    }
                }
            }
        }
    }
}

private const val POLL_MS = 3_000L

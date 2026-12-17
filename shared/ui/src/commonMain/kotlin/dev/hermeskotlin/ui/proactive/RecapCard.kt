package dev.hermeskotlin.ui.proactive

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.composables.icons.lucide.History
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.X
import com.composeunstyled.Text
import com.composeunstyled.UnstyledIcon
import com.composeunstyled.theme.Theme
import dev.hermeskotlin.core.proactive.ProactiveRecap
import dev.hermeskotlin.core.proactive.ProactiveRecapOutcome
import dev.hermeskotlin.core.proactive.ProactiveRecaps
import dev.hermeskotlin.core.proactive.ProactiveStore
import dev.hermeskotlin.core.proactive.proactiveChatKey
import dev.hermeskotlin.core.proactive.proactiveSummaryModel
import dev.hermeskotlin.designsystem.*
import dev.hermeskotlin.designsystem.components.*
import dev.hermeskotlin.ui.resources.*
import org.jetbrains.compose.resources.stringResource

/** What the recap card shows: nothing, a recap being written, the recap, or that it couldn't be written. */
internal sealed interface RecapCardState {
    data object Hidden : RecapCardState
    data object Writing : RecapCardState
    data class Ready(val text: String, val awayHours: Long) : RecapCardState
    data object Failed : RecapCardState
}

/** How long the user was away, from [seen] to [now] (epoch ms), in whole hours. */
internal fun recapAwayHours(seen: Long, now: Long): Long = ((now - seen) / 3_600_000L).coerceAtLeast(1)

/**
 * "Where we left off", above the composer of a chat that went unopened for the chosen time (Settings › Chat, off by
 * default): two to four sentences on what was being worked on, what got done and what waits on the user, written once
 * per state of the chat and kept on the device, with Play to hear it. While the chat is on screen it counts as seen.
 */
@Composable
fun ProactiveRecapCard(messageCount: Int) {
    val chat = LocalProactiveChat.current ?: return
    val sessionId = chat.sessionId ?: return
    val store = remember { proactiveKoin<ProactiveStore>() } ?: return
    val recaps = remember { proactiveKoin<ProactiveRecaps>() } ?: return
    val settingsStore = rememberProactiveSettingsStore() ?: return
    val settings = settingsStore.settings.collectAsState().value ?: return
    val afterHours = settings.proactive.recapAfterHours
    val chatKey = proactiveChatKey(chat.gateway.value, chat.profile, sessionId)
    var state by remember(chatKey) { mutableStateOf<RecapCardState>(RecapCardState.Hidden) }
    var dismissed by remember(chatKey) { mutableStateOf(false) }
    val reader = rememberProactiveReadAloud()
    val botName = chat.bot ?: stringResource(Res.string.proactive_recap_your_bot)
    // When it was last on screen, read once as it opens; from then on it is on screen, and seen as it goes.
    val openedAt = remember(chatKey) { proactiveNow() }
    var seenAtOpen by remember(chatKey) { mutableStateOf<Long?>(null) }
    var seenRead by remember(chatKey) { mutableStateOf(false) }
    LaunchedEffect(chatKey) {
        seenAtOpen = store.seen(chatKey)
        seenRead = true
        store.markSeen(chatKey, openedAt)
    }
    DisposableEffect(chatKey) {
        onDispose {
            val at = proactiveNow()
            ProactiveBackground.launch { store.markSeen(chatKey, at) }
        }
    }
    val enough = messageCount >= ProactiveRecap.MIN_MESSAGES
    LaunchedEffect(chatKey, afterHours, enough, seenRead) {
        if (!seenRead || !enough) return@LaunchedEffect
        val seen = seenAtOpen
        if (!ProactiveRecap.isDue(seen, openedAt, afterHours) || seen == null) return@LaunchedEffect
        state = RecapCardState.Writing
        val outcome = recaps.recap(
            chat.gateway, chat.profile, sessionId, botName, proactiveToday(), settings.proactiveSummaryModel(), ::proactiveStamp,
        )
        state = when (outcome) {
            is ProactiveRecapOutcome.Ready -> {
                if (settings.proactive.recapSpeak && outcome.fresh) reader.speak(RECAP_KEY + chatKey, outcome.text, chat.gateway, chat.profile)
                RecapCardState.Ready(outcome.text, recapAwayHours(seen, openedAt))
            }
            ProactiveRecapOutcome.TooShort -> RecapCardState.Hidden
            ProactiveRecapOutcome.Failed -> RecapCardState.Failed
        }
    }
    AnimatedVisibility(visible = state != RecapCardState.Hidden && !dismissed) {
        RecapCardView(
            state = state,
            onDismiss = {
                dismissed = true
                reader.stop()
            },
            play = { text -> ProactivePlayButton(reader, RECAP_KEY + chatKey, text, chat.gateway, chat.profile) },
        )
    }
}

/** The card itself, from its state, for the chat and for pictures of it. */
@Composable
internal fun RecapCardView(state: RecapCardState, onDismiss: () -> Unit, play: @Composable (String) -> Unit = {}) {
    Surface(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp)) {
        Column(Modifier.padding(start = 14.dp, end = 4.dp, top = 8.dp, bottom = 12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                UnstyledIcon(Lucide.History, contentDescription = null, tint = Theme[colors][accentText], modifier = Modifier.size(16.dp))
                val title = when (state) {
                    is RecapCardState.Ready -> stringResource(Res.string.proactive_recap_title_away, awayWords(state.awayHours))
                    else -> stringResource(Res.string.proactive_recap_title)
                }
                Text(title, style = Theme[typography][caption], color = Theme[colors][textTertiary], modifier = Modifier.weight(1f))
                if (state is RecapCardState.Ready) play(state.text)
                IconButton(Lucide.X, contentDescription = stringResource(Res.string.proactive_dismiss), onClick = onDismiss, iconSize = 16.dp)
            }
            when (state) {
                RecapCardState.Writing -> Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Spinner(Modifier.size(14.dp))
                    Text(stringResource(Res.string.proactive_recap_writing), style = Theme[typography][bodySmall], color = Theme[colors][textTertiary])
                }
                is RecapCardState.Ready -> Text(state.text, style = Theme[typography][body], color = Theme[colors][text], modifier = Modifier.padding(end = 10.dp))
                RecapCardState.Failed -> Text(stringResource(Res.string.proactive_recap_failed), style = Theme[typography][bodySmall], color = Theme[colors][textTertiary])
                RecapCardState.Hidden -> Unit
            }
        }
    }
}

@Composable
internal fun awayWords(hours: Long): String =
    if (hours < 48) stringResource(Res.string.proactive_hours, hours.toInt()) else stringResource(Res.string.proactive_days, (hours / 24).toInt())

private const val RECAP_KEY = "proactive-recap:"

package dev.hermeskotlin.ui.proactive

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.MessageSquare
import com.composables.icons.lucide.Play
import com.composables.icons.lucide.ThumbsDown
import com.composables.icons.lucide.ThumbsUp
import com.composables.icons.lucide.X
import com.composeunstyled.Text
import com.composeunstyled.theme.Theme
import dev.hermeskotlin.core.chat.ComposeDraft
import dev.hermeskotlin.core.chat.DraftStart
import dev.hermeskotlin.core.gateway.GatewayUrl
import dev.hermeskotlin.core.proactive.ProactiveIdea
import dev.hermeskotlin.core.proactive.ProactiveIdeas
import dev.hermeskotlin.core.proactive.ProactiveIdeasState
import dev.hermeskotlin.core.proactive.SessionsProactiveSource
import dev.hermeskotlin.core.proactive.proactiveChatOf
import dev.hermeskotlin.core.proactive.proactiveChatRef
import dev.hermeskotlin.core.proactive.proactiveSummaryModel
import dev.hermeskotlin.core.sessions.SessionSummary
import dev.hermeskotlin.designsystem.*
import dev.hermeskotlin.designsystem.components.*
import dev.hermeskotlin.ui.components.messageTime
import dev.hermeskotlin.ui.components.uses24HourClock
import dev.hermeskotlin.ui.resources.*
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.stringResource

/**
 * The ideas feed (off by default): a few cards written from only the chats the user allows, at most once in the
 * chosen hours, each run a paid model turn. Try it asks a bot to act on one; Open chat goes to the chat it came
 * from; Dismiss keeps it away for 90 days; thumbs up and down steer the next run.
 */
@Composable
internal fun IdeasView(gateway: GatewayUrl, profile: String?, opener: ProactiveOpener) {
    val ideas = remember { proactiveKoin<ProactiveIdeas>() } ?: return ProactiveNote(stringResource(Res.string.proactive_unavailable))
    val source = remember { proactiveKoin<SessionsProactiveSource>() }
    val settingsStore = rememberProactiveSettingsStore() ?: return ProactiveNote(stringResource(Res.string.proactive_unavailable))
    val app = settingsStore.settings.collectAsState().value ?: return
    val settings = app.proactive
    val scope = rememberCoroutineScope()
    var state by remember(gateway) { mutableStateOf<ProactiveIdeasState?>(null) }
    var writing by remember { mutableStateOf(false) }
    var picking by remember { mutableStateOf(false) }
    var chats by remember(gateway, profile) { mutableStateOf<List<SessionSummary>>(emptyList()) }

    suspend fun refresh(force: Boolean) {
        val allowed = settings.ideasChats.mapNotNull { ref ->
            val (p, id) = proactiveChatOf(ref) ?: return@mapNotNull null
            ref to (chats.firstOrNull { it.id == id && p == profile }?.displayTitle ?: id)
        }
        if (allowed.isEmpty()) return
        writing = true
        state = runCatching {
            ideas.refresh(gateway, allowed, emptyList(), settings.ideasEveryHours, proactiveToday(), app.proactiveSummaryModel(), profile, ::proactiveStamp, force)
        }.getOrNull() ?: state
        writing = false
    }
    LaunchedEffect(gateway, profile) {
        chats = source?.newest(gateway, profile, 30).orEmpty().filter { it.source != "cron" }
    }
    LaunchedEffect(gateway, settings.ideas, settings.ideasChats) {
        state = ideas.state(gateway)
        if (settings.ideas) refresh(force = false)
    }
    Column(Modifier.fillMaxSize().verticalScrollWithBar().then(TodayListPadding), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        ProactiveCard(stringResource(Res.string.proactive_ideas_title)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(stringResource(Res.string.proactive_ideas_switch), style = Theme[typography][body], color = Theme[colors][text], modifier = Modifier.weight(1f))
                Chip(stringResource(if (settings.ideas) Res.string.proactive_on else Res.string.proactive_off), selected = settings.ideas, onClick = {
                    settingsStore.update { it.copy(proactive = it.proactive.copy(ideas = !settings.ideas)) }
                })
            }
            Text(stringResource(Res.string.proactive_ideas_cost, settings.ideasEveryHours), style = Theme[typography][caption], color = Theme[colors][textTertiary])
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                for (hours in listOf(4, 8, 12, 24)) Chip(stringResource(Res.string.proactive_every_hours, hours), selected = settings.ideasEveryHours == hours, onClick = {
                    settingsStore.update { it.copy(proactive = it.proactive.copy(ideasEveryHours = hours)) }
                })
            }
            Text(
                stringResource(Res.string.proactive_ideas_chats_count, settings.ideasChats.size),
                style = Theme[typography][bodySmall],
                color = Theme[colors][textSecondary],
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(stringResource(Res.string.proactive_ideas_pick), onClick = { picking = !picking }, size = ButtonSize.Small, variant = ButtonVariant.Secondary)
                if (settings.ideas && settings.ideasChats.isNotEmpty()) {
                    Button(stringResource(Res.string.proactive_ideas_now), onClick = { scope.launch { refresh(force = true) } }, size = ButtonSize.Small, variant = ButtonVariant.Ghost, loading = writing, enabled = !writing)
                }
            }
            if (picking) {
                Text(stringResource(Res.string.proactive_ideas_pick_detail), style = Theme[typography][caption], color = Theme[colors][textTertiary])
                for (chat in chats) {
                    val ref = proactiveChatRef(profile, chat.id)
                    val on = ref in settings.ideasChats
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(chat.displayTitle, style = Theme[typography][bodySmall], color = Theme[colors][text], maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                        Chip(stringResource(if (on) Res.string.proactive_allowed else Res.string.proactive_not_allowed), selected = on, onClick = {
                            settingsStore.update { s -> s.copy(proactive = s.proactive.copy(ideasChats = if (on) s.proactive.ideasChats - ref else s.proactive.ideasChats + ref)) }
                        })
                    }
                }
            }
        }
        val s = state
        when {
            writing && s?.shown.isNullOrEmpty() -> Spinner()
            s == null -> Unit
            s.shown.isEmpty() -> ProactiveNote(
                stringResource(if (s.problem) Res.string.proactive_ideas_failed else Res.string.proactive_ideas_none),
            )
            else -> {
                if (s.at > 0) Text(stringResource(Res.string.proactive_brief_written, messageTime(s.at / 1000.0, uses24HourClock())), style = Theme[typography][caption], color = Theme[colors][textTertiary])
                for (card in s.shown) IdeaCard(
                    card,
                    rating = s.ratingOf(card),
                    onTry = { opener.open(proactiveChatOf(card.chat.orEmpty())?.first ?: profile, null, card.title, ComposeDraft(ideaTry(card), start = DraftStart.Send)) },
                    onOpen = card.chat?.let { ref -> proactiveChatOf(ref)?.let { (p, id) -> { opener.open(p, id, card.title) } } },
                    onDismiss = { scope.launch { state = ideas.change(gateway) { st, at -> st.dismiss(card, at) } } },
                    onRate = { score -> scope.launch { state = ideas.change(gateway) { st, at -> st.rate(card, score, at) } } },
                )
            }
        }
    }
}

@Composable
private fun IdeaCard(card: ProactiveIdea, rating: Int, onTry: () -> Unit, onOpen: (() -> Unit)?, onDismiss: () -> Unit, onRate: (Int) -> Unit) {
    ProactiveCard(ideaKind(card.kind), trailing = {
        IconButton(Lucide.X, contentDescription = stringResource(Res.string.proactive_dismiss), onClick = onDismiss, iconSize = 14.dp)
    }) {
        Text(card.title, style = Theme[typography][body], color = Theme[colors][text])
        card.detail?.let { Text(it, style = Theme[typography][bodySmall], color = Theme[colors][textSecondary]) }
        card.quote?.let { Text("“$it”", style = Theme[typography][caption], color = Theme[colors][textTertiary]) }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Button(stringResource(Res.string.proactive_ideas_try), onClick = onTry, size = ButtonSize.Small, variant = ButtonVariant.Secondary, leadingIcon = Lucide.Play)
            if (onOpen != null) Button(stringResource(Res.string.proactive_ideas_open), onClick = onOpen, size = ButtonSize.Small, variant = ButtonVariant.Ghost, leadingIcon = Lucide.MessageSquare)
            IconButton(Lucide.ThumbsUp, contentDescription = stringResource(Res.string.proactive_ideas_up), onClick = { onRate(if (rating > 0) 0 else 1) }, tint = Theme[colors][if (rating > 0) accentText else textTertiary], iconSize = 16.dp)
            IconButton(Lucide.ThumbsDown, contentDescription = stringResource(Res.string.proactive_ideas_down), onClick = { onRate(if (rating < 0) 0 else -1) }, tint = Theme[colors][if (rating < 0) accentText else textTertiary], iconSize = 16.dp)
        }
    }
}

@Composable
private fun ideaKind(kind: String): String = stringResource(
    when (kind) {
        "clash" -> Res.string.proactive_idea_clash
        "follow_up" -> Res.string.proactive_idea_follow_up
        "read" -> Res.string.proactive_idea_read
        "offer" -> Res.string.proactive_idea_offer
        else -> Res.string.proactive_idea_step
    },
)

/** What Try it sends: the card's action, or the card itself, for a bot to act on. */
internal fun ideaTry(card: ProactiveIdea): String = buildString {
    append("Please go ahead with this suggestion: ").append(card.action ?: card.title)
    card.detail?.let { append("\n\n(Why: ").append(it).append(')') }
}

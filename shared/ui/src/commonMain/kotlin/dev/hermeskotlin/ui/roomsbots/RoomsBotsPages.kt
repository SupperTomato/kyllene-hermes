package dev.hermeskotlin.ui.roomsbots

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.input.clearText
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.toMutableStateList
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.composables.icons.lucide.CloudOff
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.RefreshCw
import com.composables.icons.lucide.Send
import com.composeunstyled.Text
import com.composeunstyled.theme.Theme
import dev.hermeskotlin.core.bots.BotsApi
import dev.hermeskotlin.core.chat.AttentionTracker
import dev.hermeskotlin.core.chats3.AllProfilesChatsApi
import dev.hermeskotlin.core.chats3.ProfiledChat
import dev.hermeskotlin.core.connection.GatewayConnection
import dev.hermeskotlin.core.gateway.SavedGateway
import dev.hermeskotlin.core.models.HiddenTurnRunner
import dev.hermeskotlin.core.network.ApiResult
import dev.hermeskotlin.core.profiles.ProfileRoster
import dev.hermeskotlin.core.roomsbots.*
import dev.hermeskotlin.designsystem.*
import dev.hermeskotlin.designsystem.components.*
import dev.hermeskotlin.ui.chats3.Chats3Opener
import dev.hermeskotlin.ui.chats3.ProfileBadge
import dev.hermeskotlin.ui.components.EmptyState
import dev.hermeskotlin.ui.components.relativeTime
import dev.hermeskotlin.ui.resources.*
import dev.hermeskotlin.ui.sessions.ListNotice
import dev.hermeskotlin.ui.sessions.RowStatus
import dev.hermeskotlin.ui.sessions.SubpageHeader
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.stringResource
import org.koin.mp.KoinPlatform
import kotlin.time.Clock

/** The rooms-bots pages the sidebar opens in place of its list: the fleet board and the Bot Arena. */
enum class RoomsBotsPage { Fleet, Arena }

private inline fun <reified T : Any> koinOrNull(): T? = runCatching { KoinPlatform.getKoinOrNull()?.getOrNull<T>() }.getOrNull()

/** The entries to them, beside the chat list's other chips: Fleet always, Bot Arena with two bots or more. */
@Composable
internal fun RoomsBotsListEntries(roster: ProfileRoster?, onOpen: (RoomsBotsPage) -> Unit) {
    val bots = roster?.profiles?.size ?: 0
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(start = 6.dp, end = 6.dp, bottom = 4.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        Chip(text = stringResource(Res.string.fleet_title), selected = false, onClick = { onOpen(RoomsBotsPage.Fleet) })
        if (bots >= 2) Chip(text = stringResource(Res.string.arena_title), selected = false, onClick = { onOpen(RoomsBotsPage.Arena) })
    }
}

@Composable
internal fun RoomsBotsPageView(
    page: RoomsBotsPage,
    gateway: SavedGateway,
    roster: ProfileRoster?,
    opener: Chats3Opener,
    statuses: Map<String, RowStatus>,
    onBack: () -> Unit,
) {
    when (page) {
        RoomsBotsPage.Fleet -> FleetPage(gateway, roster, opener, statuses, onBack)
        RoomsBotsPage.Arena -> ArenaPage(roster, onBack)
    }
}

// --- Fleet board ---

/**
 * Every running agent on one board: each profile's chats that are working, waiting on the user, or finished in the
 * last half hour (fading), then the recent idle ones; with its questions and subagents at work, from the statuses the
 * app already follows. The chat list is read only while the board is on screen. A prompt can go to any card's chat.
 */
@Composable
private fun FleetPage(gateway: SavedGateway, roster: ProfileRoster?, opener: Chats3Opener, statuses: Map<String, RowStatus>, onBack: () -> Unit) {
    val api = remember { koinOrNull<AllProfilesChatsApi>() }
    val attention = remember { koinOrNull<AttentionTracker>() }
    val waiting by (attention?.waiting ?: MutableStateFlow(emptyMap())).collectAsState()
    var chats by remember(gateway.url) { mutableStateOf<List<ProfiledChat>?>(null) }
    var error by remember(gateway.url) { mutableStateOf<String?>(null) }
    var reload by remember { mutableIntStateOf(0) }
    LaunchedEffect(gateway.url, reload) {
        val read = api ?: return@LaunchedEffect
        // Only while the board is on screen: leaving it ends this loop.
        while (true) {
            when (val result = read.list(gateway.gatewayUrl) { roster?.profiles?.map { it.name }.orEmpty() }) {
                is ApiResult.Success -> { chats = result.value.chats; error = null }
                is ApiResult.Failed -> error = result.message
                is ApiResult.Unavailable -> error = result.message
                else -> error = ""
            }
            delay(FLEET_REFRESH_MS)
        }
    }
    val labels = remember(roster) { roster?.profiles?.associate { it.name to it.label }.orEmpty() }
    val cards = remember(chats, waiting, statuses) {
        val live = chats.orEmpty().associate { chat ->
            val status = statuses[chat.session.id]
            chat.session.id to FleetLive(
                running = status?.running == true,
                waitingOn = (waiting[chat.session.id] ?: status?.waiting)?.label,
                subagents = status?.background?.subagents ?: 0,
            )
        }
        fleetBoard(chats.orEmpty(), live, Clock.System.now().toEpochMilliseconds() / 1000.0)
    }
    var target by remember(gateway.url) { mutableStateOf<ProfiledChat?>(null) }
    Column(Modifier.fillMaxSize()) {
        SubpageHeader(title = stringResource(Res.string.fleet_title), onBack = onBack, subtitle = stringResource(Res.string.fleet_detail), actions = {
            IconButton(Lucide.RefreshCw, contentDescription = stringResource(Res.string.fleet_refresh), onClick = { reload++ })
        })
        val counts = fleetCounts(cards)
        Text(
            stringResource(Res.string.fleet_counts, counts[FleetState.Running] ?: 0, counts[FleetState.NeedsYou] ?: 0, counts[FleetState.Completed] ?: 0),
            style = Theme[typography][caption],
            color = Theme[colors][textTertiary],
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 4.dp),
        )
        Box(Modifier.weight(1f).fillMaxWidth()) {
            when {
                chats == null && error == null -> Box(Modifier.fillMaxWidth().padding(24.dp), contentAlignment = Alignment.Center) { Spinner() }
                chats == null && error != null -> EmptyState(Lucide.CloudOff, stringResource(Res.string.fleet_error), error.orEmpty(), error = true) {
                    Button(stringResource(Res.string.fleet_refresh), onClick = { reload++ }, variant = ButtonVariant.Secondary)
                }
                cards.isEmpty() -> ListNotice(stringResource(Res.string.fleet_empty))
                else -> LazyColumn(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    items(cards, key = { it.chat.key }) { card ->
                        FleetCardRow(card, labels[card.chat.profile] ?: card.chat.profile, targeted = target?.key == card.chat.key,
                            onOpen = { opener.open(card.chat.profile, card.chat.session) },
                            onTarget = { target = if (target?.key == card.chat.key) null else card.chat })
                    }
                }
            }
        }
        FleetComposer(target, labels)
    }
}

@Composable
private fun FleetCardRow(card: FleetCard, profileLabel: String, targeted: Boolean, onOpen: () -> Unit, onTarget: () -> Unit) {
    val (word, tone) = when (card.state) {
        FleetState.NeedsYou -> Res.string.fleet_state_needs_you to Theme[colors][warning]
        FleetState.Running -> Res.string.fleet_state_running to Theme[colors][accent]
        FleetState.Completed -> Res.string.fleet_state_completed to Theme[colors][success]
        FleetState.Idle -> Res.string.fleet_state_idle to Theme[colors][textMuted]
    }
    Surface(Modifier.fillMaxWidth().padding(horizontal = 10.dp).alpha(card.fade), elevated = targeted) {
        Row(
            Modifier.fillMaxWidth().clickable(onClick = onOpen).padding(horizontal = 12.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(Modifier.size(9.dp).background(tone, CircleShape))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(card.chat.session.displayTitle, style = Theme[typography][body], color = Theme[colors][text], maxLines = 1, overflow = TextOverflow.Ellipsis)
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                    ProfileBadge(profileLabel)
                    Text(stringResource(word), style = Theme[typography][caption], color = tone, maxLines = 1)
                    Text(relativeTime(card.chat.session.activityAt), style = Theme[typography][caption], color = Theme[colors][textMuted], maxLines = 1)
                }
                card.waitingOn?.let { Text(it, style = Theme[typography][caption], color = Theme[colors][warning], maxLines = 1) }
                if (card.subagents > 0) Text(stringResource(Res.string.fleet_subagents, card.subagents), style = Theme[typography][caption], color = Theme[colors][textSecondary])
            }
            IconButton(Lucide.Send, contentDescription = stringResource(Res.string.fleet_send_here, card.chat.session.displayTitle), onClick = onTarget,
                tint = if (targeted) Theme[colors][accent] else Theme[colors][textSecondary])
        }
    }
}

/** A prompt to the card picked with its send button: it goes into that chat as if typed there. */
@Composable
private fun FleetComposer(target: ProfiledChat?, labels: Map<String, String>) {
    target ?: return
    val bots = remember { koinOrNull<BotsApi>() } ?: return
    val prompt = rememberTextFieldState()
    val scope = rememberCoroutineScope()
    var sending by remember { mutableStateOf(false) }
    var said by remember(target.key) { mutableStateOf<String?>(null) }
    val sent = stringResource(Res.string.fleet_sent)
    val failed = stringResource(Res.string.fleet_send_failed)
    Column(Modifier.fillMaxWidth().padding(10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(stringResource(Res.string.fleet_to, target.session.displayTitle, labels[target.profile] ?: target.profile), style = Theme[typography][caption], color = Theme[colors][textSecondary], maxLines = 1, overflow = TextOverflow.Ellipsis)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            TextField(state = prompt, modifier = Modifier.weight(1f), placeholder = stringResource(Res.string.fleet_prompt_hint), singleLine = false, maxLines = 4, enabled = !sending)
            Button(stringResource(Res.string.fleet_send), loading = sending, enabled = prompt.text.isNotBlank() && !sending, onClick = {
                val text = prompt.text.toString().trim()
                sending = true
                scope.launch {
                    try {
                        bots.sendToChat(target.profile, target.session.id, text)
                        prompt.clearText()
                        said = sent
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        said = listOfNotNull(failed, e.message).joinToString(" ")
                    } finally {
                        sending = false
                    }
                }
            }, size = ButtonSize.Small)
        }
        said?.let { Text(it, style = Theme[typography][caption], color = Theme[colors][textTertiary]) }
    }
}

// --- Bot Arena ---

/**
 * One topic to several bots at once: each answers on its own (Single), then reads the others and revises (Battle), or
 * brainstorms while one bot merges the ideas into five points (Brainstorm). Each answer is a hidden one-off turn, so
 * nothing lands in the bots' chats. It runs only when the user taps Start and confirms how many paid turns it takes,
 * and Stop (or leaving the page) ends it.
 */
@Composable
private fun ArenaPage(roster: ProfileRoster?, onBack: () -> Unit) {
    val profiles = roster?.profiles.orEmpty()
    val picked = remember { mutableListOf<String>().toMutableStateList() }
    var mode by remember { mutableStateOf(ArenaMode.Single) }
    val topic = rememberTextFieldState()
    var confirming by remember { mutableStateOf(false) }
    var answers by remember { mutableStateOf<List<ArenaAnswer>>(emptyList()) }
    var live by remember { mutableStateOf<Map<Pair<String, Int>, String>>(emptyMap()) }
    var job by remember { mutableStateOf<Job?>(null) }
    val scope = rememberCoroutineScope()
    val runner = remember { koinOrNull<GatewayConnection>()?.let(::HiddenTurnRunner) }
    val labels = profiles.associate { it.name to it.label }
    val running = job?.isActive == true
    val topicText = topic.text.toString().trim()
    val turns = arenaTurns(mode, picked.size)
    val failedWord = stringResource(Res.string.arena_failed)

    fun start() {
        val bots = picked.toList()
        val subject = topicText
        val run = runner ?: return
        answers = emptyList()
        live = emptyMap()
        job = scope.launch {
            suspend fun ask(bot: String, round: Int, prompt: String): ArenaAnswer {
                val result = run.run(bot, null, null, prompt) { text -> live = live + ((bot to round) to text) }
                val answer = ArenaAnswer(bot, round, result.text, result.error ?: failedWord.takeIf { result.text.isBlank() })
                answers = answers + answer
                return answer
            }
            suspend fun everyone(round: Int, prompt: (String) -> String): List<ArenaAnswer> = coroutineScope {
                bots.map { bot -> async { ask(bot, round, prompt(bot)) } }.awaitAll()
            }
            when (mode) {
                ArenaMode.Single -> everyone(1) { ArenaPrompts.first(subject) }
                ArenaMode.Battle -> {
                    val first = everyone(1) { ArenaPrompts.first(subject) }
                    everyone(2) { bot -> ArenaPrompts.battle(subject, first.firstOrNull { it.bot == bot }?.text.orEmpty(), arenaOthers(first, bot)) }
                }
                ArenaMode.Brainstorm -> {
                    val ideas = everyone(1) { ArenaPrompts.brainstorm(subject) }
                    val good = ideas.filter { it.ok }.map { it.bot to it.text }
                    if (good.isNotEmpty()) ask(bots.first(), 2, ArenaPrompts.synthesis(subject, good))
                }
            }
        }
    }

    if (confirming) Dialog(
        visible = true,
        onDismissRequest = { confirming = false },
        title = stringResource(Res.string.arena_confirm_title),
        message = stringResource(Res.string.arena_confirm_detail, picked.size, turns),
        actions = {
            Button(stringResource(Res.string.arena_cancel), onClick = { confirming = false }, variant = ButtonVariant.Ghost, size = ButtonSize.Small)
            Button(stringResource(Res.string.arena_start), onClick = { confirming = false; start() }, variant = ButtonVariant.Primary, size = ButtonSize.Small)
        },
    )
    Column(Modifier.fillMaxSize()) {
        SubpageHeader(title = stringResource(Res.string.arena_title), onBack = onBack, subtitle = stringResource(Res.string.arena_detail))
        Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()).padding(12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            SectionLabel(stringResource(Res.string.arena_pick_bots, ARENA_MAX_BOTS))
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                profiles.forEach { profile ->
                    val on = profile.name in picked
                    Chip(text = profile.label, selected = on, onClick = {
                        if (running) return@Chip
                        if (on) picked.remove(profile.name) else if (picked.size < ARENA_MAX_BOTS) picked.add(profile.name)
                    })
                }
            }
            val single = stringResource(Res.string.arena_mode_single)
            val battle = stringResource(Res.string.arena_mode_battle)
            val brainstorm = stringResource(Res.string.arena_mode_brainstorm)
            SegmentedControl(options = ArenaMode.entries, selected = mode, onSelect = { if (!running) mode = it }, optionLabel = { m ->
                when (m) { ArenaMode.Single -> single; ArenaMode.Battle -> battle; ArenaMode.Brainstorm -> brainstorm }
            })
            Text(
                stringResource(when (mode) {
                    ArenaMode.Single -> Res.string.arena_mode_single_detail
                    ArenaMode.Battle -> Res.string.arena_mode_battle_detail
                    ArenaMode.Brainstorm -> Res.string.arena_mode_brainstorm_detail
                }),
                style = Theme[typography][caption],
                color = Theme[colors][textSecondary],
            )
            TextField(state = topic, label = stringResource(Res.string.arena_topic), placeholder = stringResource(Res.string.arena_topic_hint), singleLine = false, maxLines = 4, enabled = !running)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                if (running) {
                    Button(stringResource(Res.string.arena_stop), onClick = { job?.cancel(); job = null }, variant = ButtonVariant.Danger, size = ButtonSize.Small)
                    Spinner(Modifier.size(16.dp))
                } else {
                    Button(stringResource(Res.string.arena_start), onClick = { confirming = true }, variant = ButtonVariant.Primary, size = ButtonSize.Small,
                        enabled = runner != null && arenaReady(topicText, picked.size))
                }
                if (picked.size >= 2) Text(stringResource(Res.string.arena_turns, turns), style = Theme[typography][caption], color = Theme[colors][textTertiary])
            }
            val rounds = (answers.map { it.round } + live.keys.map { it.second }).distinct().sorted()
            rounds.forEach { round ->
                SectionLabel(stringResource(when {
                    round == 1 && mode == ArenaMode.Brainstorm -> Res.string.arena_round_ideas
                    round == 2 && mode == ArenaMode.Brainstorm -> Res.string.arena_round_synthesis
                    round == 2 -> Res.string.arena_round_revised
                    else -> Res.string.arena_round_answers
                }))
                val bots = (answers.filter { it.round == round }.map { it.bot } + live.keys.filter { it.second == round }.map { it.first }).distinct()
                bots.forEach { bot ->
                    val done = answers.firstOrNull { it.bot == bot && it.round == round }
                    Surface(Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(labels[bot] ?: bot, style = Theme[typography][bodySmall], color = Theme[colors][accent])
                            val failure = done?.error
                            if (failure != null) Text(failure, style = Theme[typography][caption], color = Theme[colors][danger])
                            else SelectionContainer { MarkdownText(done?.text ?: live[bot to round].orEmpty()) }
                        }
                    }
                }
            }
        }
    }
}

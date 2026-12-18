package dev.hermeskotlin.wear

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.wear.compose.material3.ButtonDefaults
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.wear.compose.foundation.lazy.TransformingLazyColumn
import androidx.wear.compose.foundation.lazy.TransformingLazyColumnState
import androidx.wear.compose.foundation.lazy.rememberTransformingLazyColumnState
import androidx.wear.compose.material3.Button
import androidx.wear.compose.material3.Icon
import androidx.wear.compose.material3.IconButton
import androidx.wear.compose.material3.MaterialTheme
import androidx.wear.compose.material3.ScreenScaffold
import androidx.wear.compose.material3.Text
import dev.hermeskotlin.wearlink.HistoryFailure
import dev.hermeskotlin.wearlink.HistoryMessage

// A reply can be visible inline while its root is on an older page.
internal val HistoryMessage.threadActionRow: Long? get() = replyThreadRow.takeIf { replyThreadRoot == null }

/** Gateway-backed reading with the watch's existing local voice for optional read-aloud. */
@Composable
internal fun WatchHistoryScreen(link: WatchLink, store: WatchStore, speech: SpeechOut) {
    val page by link.history.collectAsState()
    val loading by link.historyLoading.collectAsState()
    val chat by store.chat.collectAsState()
    val phone by link.phone.collectAsState()
    val state = rememberTransformingLazyColumnState()
    var refreshOnEntry by rememberSaveable { mutableStateOf(true) }
    var positioned by rememberSaveable(chat.id, chat.botProfile, chat.scope) { mutableStateOf(false) }
    val selectedChat = chat.id.takeIf { chat.botProfile == null }
    var thread by rememberSaveable(selectedChat, chat.botProfile, chat.scope) { mutableStateOf<Long?>(null) }
    var draft by rememberSaveable(thread) { mutableStateOf("") }
    var pendingAsk by rememberSaveable(selectedChat, chat.botProfile, chat.scope) { mutableStateOf<String?>(null) }
    var pendingRoot by rememberSaveable(selectedChat, chat.botProfile, chat.scope) { mutableStateOf<Long?>(null) }
    var replyError by rememberSaveable(thread) { mutableStateOf<String?>(null) }
    val threadChanged = stringResource(R.string.wear_history_transcript_changed)
    val turn by link.turn.collectAsState()
    BackHandler(enabled = thread != null) { thread = null }
    DisposableEffect(link, thread) {
        link.showReplyThread(thread)
        onDispose { link.showReplyThread(null) }
    }
    LaunchedEffect(turn?.running, turn?.askId) {
        // The saved draft and pending ID can outlive the in-memory turn after process death.
        if (pendingAsk != null && pendingAsk != link.turn.value?.askId) {
            pendingAsk = null
            pendingRoot = null
            return@LaunchedEffect
        }
        val completed = turn?.takeIf { !it.running && it.askId == pendingAsk } ?: return@LaunchedEffect
        val done = completed.update.phase == dev.hermeskotlin.wearlink.ReplyPhase.Done
        if (thread == pendingRoot) {
            replyError = completed.update.error
            if (done && draft.trim() == completed.asked) draft = ""
        }
        pendingAsk = null
        pendingRoot = null
        if (done) link.readHistory(replacePending = true)
    }
    // Short pieces stay scrollable within the narrow middle of a round display, even for a very long answer.
    val pieces = remember(page?.messages, thread) {
        val messages = page?.messages.orEmpty()
        val shown = thread?.let { root -> messages.filter { it.replyThreadRow == root || it.replyThreadRoot == root } }
            ?: messages.filter { row -> row.replyThreadRoot == null || messages.none { it.replyThreadRow == row.replyThreadRoot } }
        shown.flatMap { message ->
            val parts = historyTextParts(message.text)
            parts.mapIndexed { index, text ->
                HistoryPiece("${message.id}:$index", message.role, text,
                    message.text.takeIf { message.role == "assistant" && index == parts.lastIndex },
                    message.threadActionRow.takeIf { index == parts.lastIndex }, message.replyThreadCount)
            }
        }
    }
    LaunchedEffect(chat.id, chat.botProfile, chat.scope, phone == PhoneState.Ready) {
        if (phone == PhoneState.Ready) {
            link.loadHistory(onEntry = refreshOnEntry)
            refreshOnEntry = false
        }
    }
    LaunchedEffect(page?.request?.requestId, pieces.size, loading, refreshOnEntry) {
        if (!refreshOnEntry && !positioned && !link.historyLoading.value && pieces.isNotEmpty()) {
            state.scrollToItem(pieces.size + 1)
            positioned = true
        }
    }
    LaunchedEffect(state, positioned) {
        snapshotFlow {
            if (positioned && state.isScrollInProgress && state.lastScrolledBackward && state.anchorItemIndex <= 1 &&
                !loading && page?.error == null) page?.nextOffset else null
        }.collect { if (it != null) link.readHistory(older = true) }
    }
    // A bot answers under its own name (the title its pick saved); an ordinary chat is Hermes.
    val replier = chat.botProfile?.let { chat.title ?: it } ?: stringResource(R.string.wear_history_assistant)
    val error = page?.failure?.let { stringResource(it.messageRes()) } ?: page?.error
    val empty = if (page == null) {
        if (phone == PhoneState.Ready) stringResource(R.string.wear_history_prompt) else stringResource(R.string.wear_phone_not_connected_detail)
    } else if (page?.nextOffset != null) stringResource(R.string.wear_history_empty_page) else stringResource(R.string.wear_history_empty)
    LunaHistoryView(
        title = chat.title ?: stringResource(R.string.wear_history_title),
        replier = replier,
        pieces = pieces,
        loading = loading,
        error = error,
        empty = empty,
        canLoadOlder = page?.nextOffset != null,
        state = state,
        onOlder = { link.readHistory(older = true) },
        onRefresh = { positioned = false; link.readHistory() },
        onRead = { id, text -> speech.say("history:$id", spokenText(text)) },
        inThread = thread != null,
        onOpenThread = if (chat.botProfile != null) { root: Long -> thread = root } else null,
        threadComposer = if (thread == null) null else {
            {
                Column(Modifier.fillMaxWidth().padding(horizontal = 28.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    replyError?.let { Text(it, style = geist(13, color = Danger)) }
                    val label = stringResource(R.string.wear_reply_in_thread)
                    BasicTextField(
                        draft, { draft = it },
                        textStyle = geist(14, color = Text1, line = 20),
                        modifier = Modifier.fillMaxWidth(),
                        decorationBox = { field ->
                            Column {
                                if (draft.isEmpty()) Text(label, style = geist(14, color = Text2))
                                field()
                            }
                        },
                    )
                    LunaWatchPill(stringResource(R.string.wear_reply_send), icon = null, gold = true, onClick = send@{
                        val root = thread ?: return@send
                        if (draft.isBlank() || pendingAsk != null || phone != PhoneState.Ready || turn?.running == true) return@send
                        pendingAsk = link.replyInThread(root, draft)
                        pendingRoot = root.takeIf { pendingAsk != null }
                        replyError = threadChanged.takeIf { pendingAsk == null }
                    })
                    LunaWatchPill(stringResource(R.string.wear_thread_back), icon = null, gold = false, onClick = { thread = null })
                }
            }
        },
    )
}

/**
 * A chat read on the watch: its title in Sora, Earlier and Refresh as glass buttons, what you said in warm gold bubbles
 * and the replies as plain text under the moon and the replier's name, as on the phone. [empty] is what shows when
 * there's nothing to read.
 */
@Composable
internal fun LunaHistoryView(
    title: String,
    replier: String,
    pieces: List<HistoryPiece>,
    loading: Boolean,
    error: String?,
    empty: String,
    canLoadOlder: Boolean,
    onOlder: () -> Unit,
    onRefresh: () -> Unit,
    onRead: (id: String, text: String) -> Unit,
    state: TransformingLazyColumnState = rememberTransformingLazyColumnState(),
    inThread: Boolean = false,
    onOpenThread: ((Long) -> Unit)? = null,
    threadComposer: (@Composable () -> Unit)? = null,
) {
    val glass = ButtonDefaults.buttonColors(containerColor = LunaWatchGlass2, contentColor = Text1)
    ScreenScaffold(
        scrollState = state,
        modifier = Modifier.halo(OrbMood.Idle, MaterialTheme.colorScheme.primaryContainer),
        contentPadding = LunaWatchScrollPadding,
    ) { padding ->
        TransformingLazyColumn(
            state = state,
            contentPadding = padding,
            modifier = Modifier.fillMaxSize().watchScrollEdges(state),
        ) {
            item(key = "title") {
                Text(if (inThread) stringResource(R.string.wear_reply_thread) else title, modifier = Modifier.fillMaxWidth().padding(horizontal = 32.dp, vertical = 4.dp),
                    style = sora(15), textAlign = TextAlign.Center, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
            item(key = "older") {
                // Centred, as the round screen narrows towards its top and bottom; what happened reads before Refresh.
                Column(Modifier.fillMaxWidth().padding(horizontal = 28.dp), verticalArrangement = Arrangement.spacedBy(4.dp),
                    horizontalAlignment = Alignment.CenterHorizontally) {
                    if (canLoadOlder) Button(onClick = onOlder, enabled = !loading, colors = glass,
                        label = { Text(stringResource(R.string.wear_history_earlier), style = geist(14, FontWeight.Medium)) })
                    if (loading) Text(stringResource(R.string.wear_history_loading), modifier = Modifier.fillMaxWidth(), style = geist(13, color = Text2), textAlign = TextAlign.Center)
                    if (error != null) Text(error, style = geist(13, color = Danger), textAlign = TextAlign.Center)
                    if (!loading && pieces.isEmpty() && error == null) Text(empty, style = geist(13, color = Text2), textAlign = TextAlign.Center)
                    if (!loading) LunaWatchPill(stringResource(R.string.wear_history_refresh), icon = null, gold = false, onClick = onRefresh)
                }
            }
            pieces.forEach { (id, role, text, readAloud, threadRow, count) ->
                item(key = id) {
                    Column(Modifier.fillMaxWidth()) {
                        if (role == "user") {
                            HistoryYou(stringResource(R.string.wear_history_you), text)
                        } else {
                            HistoryReply(replier, text, readAloud?.let { { onRead(id, it) } })
                        }
                        // A Bot Chat reply opens its reply thread (PR #678): Reply in thread, or View (n) once it has one.
                        if (!inThread && threadRow != null && onOpenThread != null) {
                            Box(Modifier.fillMaxWidth().padding(horizontal = 28.dp), contentAlignment = Alignment.Center) {
                                LunaWatchPill(
                                    if (count == 0) stringResource(R.string.wear_reply_in_thread)
                                    else stringResource(R.string.wear_view_reply_thread, count),
                                    icon = null, gold = false, onClick = { onOpenThread(threadRow) },
                                )
                            }
                        }
                    }
                }
            }
            if (threadComposer != null) item(key = "thread-composer") { threadComposer() }
        }
    }
}

/** What you said: a warm gold bubble at the right, as the phone's user bubbles. */
@Composable
private fun HistoryYou(label: String, text: String) {
    Box(Modifier.fillMaxWidth().padding(start = 48.dp, end = 34.dp, top = 6.dp, bottom = 2.dp), contentAlignment = Alignment.CenterEnd) {
        Text(
            text,
            modifier = Modifier
                .clip(RoundedCornerShape(16.dp, 16.dp, 4.dp, 16.dp))
                .background(LunaGoldSoft)
                .semantics { contentDescription = "$label: $text" }
                .padding(horizontal = 12.dp, vertical = 8.dp),
            style = geist(14, color = LunaOnUserBubble, line = 19),
        )
    }
}

/** Hermes's (or a bot's) reply: plain text under its name and a small moon, with read-aloud on its last part. */
@Composable
private fun HistoryReply(name: String, text: String, onRead: (() -> Unit)?) {
    Column(Modifier.fillMaxWidth().padding(horizontal = 32.dp, vertical = 6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Box(Modifier.size(14.dp).drawBehind { drawMoonDisc(center, size.minDimension / 2, WatchMoonPhase.Full, craters = false) })
            Text(name, style = geist(12, FontWeight.SemiBold, Text2), maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Text(text, style = geist(14, color = Text1, line = 20))
        if (onRead != null) IconButton(onClick = onRead) {
            Icon(painterResource(R.drawable.ic_volume), stringResource(R.string.wear_history_read), tint = Text2, modifier = Modifier.size(20.dp))
        }
    }
}

/** The text on a user bubble (`--on-user` at Night): cream. */
private val LunaOnUserBubble = Color(0xFFF8EEDA)

private fun HistoryFailure.messageRes(): Int = when (this) {
    HistoryFailure.SignIn -> R.string.wear_history_sign_in
    HistoryFailure.SelectionChanged -> R.string.wear_history_selection_changed
    HistoryFailure.GatewayUnavailable -> R.string.wear_history_gateway_unavailable
    HistoryFailure.BotUnavailable -> R.string.wear_history_bot_unavailable
    HistoryFailure.NoBotHistory -> R.string.wear_history_no_bot_history
    HistoryFailure.ChooseChat -> R.string.wear_history_choose_chat
    HistoryFailure.ReadFailed -> R.string.wear_history_read_failed
    HistoryFailure.GatewayTimeout -> R.string.wear_history_gateway_timeout
    HistoryFailure.RateLimited -> R.string.wear_history_rate_limited
    HistoryFailure.PageTooLarge -> R.string.wear_history_page_too_large
    HistoryFailure.TranscriptChanged -> R.string.wear_history_transcript_changed
}

internal data class HistoryPiece(
    val id: String, val role: String, val text: String, val readAloud: String?,
    val threadRow: Long? = null, val replyThreadCount: Int = 0,
)

internal fun historyTextParts(text: String): List<String> = buildList {
    var start = 0
    while (start < text.length) {
        var end = minOf(start + 600, text.length)
        // Each part is rendered alone: keep both halves of an emoji or other supplementary character together.
        if (end < text.length && text[end - 1].isHighSurrogate() && text[end].isLowSurrogate()) end--
        add(text.substring(start, end))
        start = end
    }
}

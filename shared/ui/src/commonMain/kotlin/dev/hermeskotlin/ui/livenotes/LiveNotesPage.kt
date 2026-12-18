package dev.hermeskotlin.ui.livenotes

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.graphics.Brush
import com.composables.icons.lucide.BookOpen
import com.composables.icons.lucide.CircleHelp
import com.composables.icons.lucide.FlaskConical
import com.composables.icons.lucide.Lightbulb
import com.composables.icons.lucide.ListTree
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.Star
import dev.hermeskotlin.designsystem.*
import dev.hermeskotlin.designsystem.components.*
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog as WindowDialog
import com.composables.icons.lucide.Copy
import com.composables.icons.lucide.Download
import com.composables.icons.lucide.MessageSquarePlus
import com.composables.icons.lucide.Mic
import com.composables.icons.lucide.NotebookPen
import com.composables.icons.lucide.Share2
import com.composables.icons.lucide.Square
import com.composables.icons.lucide.Trash2
import com.composeunstyled.Text
import com.composeunstyled.theme.Theme
import dev.hermeskotlin.core.chat.ChatLinks
import dev.hermeskotlin.core.chat.ComposeDraft
import dev.hermeskotlin.core.chat.OutgoingAttachment
import dev.hermeskotlin.core.livenotes.LIVE_NOTES_CARD_CHOICES
import dev.hermeskotlin.core.livenotes.LIVE_NOTES_CARD_SECONDS
import dev.hermeskotlin.core.livenotes.LiveNotes
import dev.hermeskotlin.core.livenotes.LiveNotesBackend
import dev.hermeskotlin.core.livenotes.LiveNotesCard
import dev.hermeskotlin.core.livenotes.LiveNotesCardType
import dev.hermeskotlin.core.livenotes.LiveNotesProblem
import dev.hermeskotlin.core.livenotes.LiveNotesState
import dev.hermeskotlin.core.settings.SettingsStore
import dev.hermeskotlin.designsystem.text as textColor
import dev.hermeskotlin.ui.PlatformBackHandler
import dev.hermeskotlin.ui.chat.FolderPageFrame
import dev.hermeskotlin.ui.chat.rememberMediaActions
import dev.hermeskotlin.ui.fullScreenDialogProperties
import dev.hermeskotlin.ui.isDesktop
import dev.hermeskotlin.ui.resources.*
import dev.hermeskotlin.ui.sessions.SubpageHeader
import dev.hermeskotlin.ui.voice.rememberMicrophonePermission
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.stringResource
import kotlin.time.Clock

/** Which part of the notes the page shows. */
internal enum class LiveNotesTab { Insights, Outline, Transcript }

/**
 * Live notes: a lecture or meeting listener. Start listens (nothing goes to the gateway before), with what the session is
 * about as context; the transcript, the insight cards and the running outline grow as it goes, also with the page closed
 * (the phone's notification says it's listening). The notes export as Markdown, or open in a new chat's composer.
 */
@Composable
internal fun LiveNotesPage(
    notes: LiveNotes,
    /** The gateway and profile the notes are taken with, made when Start is pressed. */
    backend: () -> LiveNotesBackend?,
    settings: SettingsStore?,
    links: ChatLinks?,
    onDismiss: () -> Unit,
) {
    val state by notes.state.collectAsState()
    var tab by rememberSaveable { mutableStateOf(LiveNotesTab.Insights) }
    var confirmClear by remember { mutableStateOf(false) }
    var noGateway by remember { mutableStateOf(false) }
    var micDenied by remember { mutableStateOf(false) }
    val microphone = rememberMicrophonePermission()
    val saved = settings?.settings?.value
    val context = rememberTextFieldState(state.doc.context.ifBlank { saved?.liveNotesContext.orEmpty() })
    val cardSeconds = saved?.liveNotesCardSeconds ?: state.cardSeconds
    // What's typed is the context from now on, and kept for the next session.
    LaunchedEffect(context) {
        snapshotFlow { context.text.toString() }.drop(1).collectLatest { typed ->
            delay(500)
            notes.setContext(typed)
            settings?.update { it.copy(liveNotesContext = typed.trim()) }
        }
    }
    val now by produceNow(state.since != null)
    val texts = liveNotesTexts()
    val media = rememberMediaActions()
    val clipboard = LocalClipboardManager.current
    val scope = rememberCoroutineScope()

    fun start() {
        val made = backend()
        if (made == null) {
            noGateway = true
            return
        }
        noGateway = false
        microphone.withMicrophone(onDenied = { micDenied = true }) {
            micDenied = false
            notes.setContext(context.text.toString())
            notes.start(made, cardSeconds)
        }
    }

    WindowDialog(onDismissRequest = onDismiss, properties = fullScreenDialogProperties()) {
        PlatformBackHandler(enabled = !confirmClear, onBack = onDismiss)
        FolderPageFrame {
            LiveNotesView(
                state = state,
                now = now,
                context = context,
                cardSeconds = cardSeconds,
                problem = when {
                    noGateway -> stringResource(Res.string.port2_live_notes_no_gateway)
                    micDenied -> stringResource(Res.string.port2_live_notes_problem_microphone)
                    // A voice chat has the microphone: Live notes carries on after it (FU-1).
                    state.pausedForCall -> stringResource(Res.string.lc3_notes_paused)
                    else -> state.problem?.let { liveNotesProblemText(it) }
                },
                tab = tab,
                onTab = { tab = it },
                onBack = onDismiss,
                onStart = ::start,
                onStop = notes::stop,
                onCardSeconds = { seconds -> settings?.update { it.copy(liveNotesCardSeconds = seconds) } },
                onExport = {
                    val (name, bytes) = liveNotesFile(state, texts)
                    if (isDesktop) scope.launch { media.saveOutcome(bytes, name) } else media.share(bytes, name)
                },
                onCopy = { clipboard.setText(AnnotatedString(liveNotesFile(state, texts).second.decodeToString())) },
                onNewChat = links?.let { chats ->
                    {
                        val (name, bytes) = liveNotesFile(state, texts)
                        chats.newChat(ComposeDraft(attachments = listOf(OutgoingAttachment("live-notes-${state.begunAt ?: 0}", name, "text/markdown", bytes))))
                        onDismiss()
                    }
                },
                onClear = { confirmClear = true },
            )
        }
        Dialog(
            visible = confirmClear,
            onDismissRequest = { confirmClear = false },
            title = stringResource(Res.string.port2_live_notes_clear_title),
            message = stringResource(Res.string.port2_live_notes_clear_text),
            actions = {
                Button(stringResource(Res.string.port2_live_notes_cancel), onClick = { confirmClear = false }, variant = ButtonVariant.Ghost)
                Button(stringResource(Res.string.port2_live_notes_clear_confirm), onClick = {
                    confirmClear = false
                    notes.clear()
                }, variant = ButtonVariant.Danger)
            },
        )
    }
}

/** The page itself, drawn from [state]: the header and its actions, the context, Start or Stop, and the notes. */
@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
internal fun ColumnScope.LiveNotesView(
    state: LiveNotesState,
    now: Long,
    context: TextFieldState,
    cardSeconds: Int,
    problem: String?,
    tab: LiveNotesTab,
    onTab: (LiveNotesTab) -> Unit,
    onBack: () -> Unit,
    onStart: () -> Unit,
    onStop: () -> Unit,
    onCardSeconds: (Int) -> Unit,
    onExport: () -> Unit,
    onCopy: () -> Unit,
    onNewChat: (() -> Unit)?,
    onClear: () -> Unit,
) {
    val empty = state.doc.empty
    SubpageHeader(
        stringResource(Res.string.port2_live_notes_title),
        onBack = onBack,
        subtitle = liveNotesStatus(state, now),
        actions = {
            IconButton(
                if (isDesktop) Lucide.Download else Lucide.Share2,
                stringResource(if (isDesktop) Res.string.port2_live_notes_save else Res.string.port2_live_notes_share),
                onClick = onExport,
                enabled = !empty,
            )
            IconButton(Lucide.Trash2, stringResource(Res.string.port2_live_notes_clear), onClick = onClear, enabled = !empty && !state.busy)
        },
    )
    Column(Modifier.fillMaxWidth().padding(horizontal = 12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        TextField(
            context,
            label = stringResource(Res.string.port2_live_notes_context_label),
            placeholder = stringResource(Res.string.port2_live_notes_context_placeholder),
            modifier = Modifier.fillMaxWidth(),
            leadingIcon = Lucide.BookOpen,
        )
        Row(Modifier.padding(start = 12.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(stringResource(Res.string.port2_live_notes_cards_every), style = Theme[typography][bodySmall], color = Theme[colors][textSecondary])
            val labels = LIVE_NOTES_CARD_CHOICES.associateWith { stringResource(Res.string.port2_live_notes_seconds, it) }
            SegmentedControl(
                options = LIVE_NOTES_CARD_CHOICES,
                selected = cardSeconds.takeIf { it in LIVE_NOTES_CARD_CHOICES } ?: LIVE_NOTES_CARD_SECONDS,
                onSelect = onCardSeconds,
                optionLabel = { labels.getValue(it) },
                modifier = Modifier.weight(1f),
                enabled = !state.busy,
            )
        }
        ListenBar(state = state, onStart = onStart, onStop = onStop)
        // Copy and a new chat beside the notes once there are some: the page's bar keeps only Share and Clear, so its
        // title has room.
        if (!empty) {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                SuggestionChip(stringResource(Res.string.port2_live_notes_copy), onClick = onCopy, icon = Lucide.Copy)
                if (onNewChat != null && !state.busy) {
                    SuggestionChip(stringResource(Res.string.port2_live_notes_new_chat), onClick = onNewChat, icon = Lucide.MessageSquarePlus)
                }
            }
        }
        if (problem != null) Text(problem, style = Theme[typography][bodySmall], color = Theme[colors][danger], modifier = Modifier.padding(horizontal = 12.dp))
        if (empty && !state.busy) {
            Text(
                stringResource(Res.string.port2_live_notes_privacy),
                style = Theme[typography][caption],
                color = Theme[colors][textTertiary],
                modifier = Modifier.padding(horizontal = 12.dp),
            )
        }
        val insights = stringResource(Res.string.port2_live_notes_tab_insights)
        val outline = stringResource(Res.string.port2_live_notes_tab_outline)
        val transcript = stringResource(Res.string.port2_live_notes_tab_transcript)
        SegmentedControl(
            options = LiveNotesTab.entries,
            selected = tab,
            onSelect = onTab,
            optionLabel = {
                when (it) {
                    LiveNotesTab.Insights -> insights
                    LiveNotesTab.Outline -> outline
                    LiveNotesTab.Transcript -> transcript
                }
            },
            optionIcon = {
                when (it) {
                    LiveNotesTab.Insights -> Lucide.Lightbulb
                    LiveNotesTab.Outline -> Lucide.ListTree
                    LiveNotesTab.Transcript -> Lucide.NotebookPen
                }
            },
            optionBadge = { if (it == LiveNotesTab.Insights && state.doc.cards.isNotEmpty()) state.doc.cards.size.toString() else null },
            modifier = Modifier.fillMaxWidth(),
        )
    }
    Box(Modifier.weight(1f).fillMaxWidth().padding(top = 8.dp)) {
        when (tab) {
            LiveNotesTab.Insights -> InsightCards(state.doc.cards)
            LiveNotesTab.Outline -> Outline(state.doc.outline)
            LiveNotesTab.Transcript -> Transcript(state.doc.sentences, state.pending)
        }
    }
}

/** Start or Stop on a glass card, with the moon listening and the microphone's level while it does. */
@Composable
private fun ListenBar(state: LiveNotesState, onStart: () -> Unit, onStop: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().glass(RoundedCornerShape(22.dp)).padding(start = 12.dp, end = 12.dp, top = 10.dp, bottom = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        MoonOrb(
            36.dp,
            when {
                state.listening -> MoonOrbState.Listening(dev.hermeskotlin.ui.voice.lunaVoiceLevel(state.level))
                state.finishing -> MoonOrbState.Thinking
                else -> MoonOrbState.Idle
            },
            Modifier.padding(4.dp),
        )
        when {
            state.listening -> Button(
                stringResource(Res.string.port2_live_notes_stop),
                onClick = onStop,
                variant = ButtonVariant.Danger,
                leadingIcon = Lucide.Square,
            )
            state.finishing -> Button(stringResource(Res.string.port2_live_notes_stop), onClick = {}, loading = true, variant = ButtonVariant.Secondary)
            else -> Button(
                stringResource(if (state.doc.empty) Res.string.port2_live_notes_start else Res.string.port2_live_notes_resume),
                onClick = onStart,
                leadingIcon = Lucide.Mic,
                // The page's one gold action, across the card.
                modifier = Modifier.weight(1f),
            )
        }
        if (state.listening) LevelMeter(state.level, Modifier.weight(1f)) else if (state.finishing) Spacer(Modifier.weight(1f))
    }
}

@Composable
private fun LevelMeter(level: Float, modifier: Modifier) {
    val track = Theme[colors][surface3]
    // The slider's gold: from the deep gold to the gold, as Luna's fills run.
    val fill = Brush.horizontalGradient(listOf(Theme[colors][accentLow], Theme[colors][accent]))
    Box(modifier.height(6.dp).clip(CircleShape).background(track)) {
        Box(Modifier.fillMaxHeight().fillMaxWidth(dev.hermeskotlin.ui.voice.lunaVoiceLevel(level)).clip(CircleShape).background(fill))
    }
}

@Composable
private fun InsightCards(cards: List<LiveNotesCard>) {
    if (cards.isEmpty()) return Empty(stringResource(Res.string.port2_live_notes_insights_empty))
    // The newest first: what was just said is at hand.
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        items(cards.asReversed(), key = { "${it.atMs}:${it.text.hashCode()}" }) { card ->
            Surface(Modifier.fillMaxWidth().padding(horizontal = 12.dp)) {
                Row(Modifier.padding(12.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    val (icon, tint) = liveNotesCardLook(card.type)
                    TintedIcon(icon, tint, size = TintedIconSize.Medium)
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            liveNotesTypeLabel(card.type),
                            style = Theme[typography][label],
                            color = Theme[colors][textSecondary],
                        )
                        Text(card.text, style = Theme[typography][body], color = Theme[colors][textColor])
                    }
                }
            }
        }
    }
}

/** Each kind of insight's icon and tint circle: exam points in amber, questions in rose, and so on. */
@Composable
private fun liveNotesCardLook(type: LiveNotesCardType): Pair<androidx.compose.ui.graphics.vector.ImageVector, androidx.compose.ui.graphics.Color> = when (type) {
    LiveNotesCardType.Concept -> Lucide.Lightbulb to Theme[colors][tintPeriwinkle]
    LiveNotesCardType.Definition -> Lucide.BookOpen to Theme[colors][tintLilac]
    LiveNotesCardType.ExamPoint -> Lucide.Star to Theme[colors][tintAmber]
    LiveNotesCardType.Example -> Lucide.FlaskConical to Theme[colors][tintMint]
    LiveNotesCardType.Question -> Lucide.CircleHelp to Theme[colors][tintRose]
    LiveNotesCardType.Recap -> Lucide.ListTree to Theme[colors][tintSky]
}

@Composable
private fun Outline(outline: String) {
    if (outline.isBlank()) return Empty(stringResource(Res.string.port2_live_notes_outline_empty))
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(start = 12.dp, end = 12.dp, bottom = 24.dp)) {
        Box(Modifier.fillMaxWidth().glass(RoundedCornerShape(22.dp)).padding(horizontal = 12.dp, vertical = 12.dp)) { MarkdownText(outline) }
    }
}

@Composable
private fun Transcript(sentences: List<String>, pending: Int) {
    if (sentences.isEmpty() && pending == 0) return Empty(stringResource(Res.string.port2_live_notes_transcript_empty))
    val list = rememberLazyListState()
    // The latest words in view as they come, unless the person scrolled up to read.
    LaunchedEffect(sentences.size) {
        val last = list.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0
        if (sentences.isNotEmpty() && last >= sentences.size - 3) list.animateScrollToItem(sentences.size)
    }
    LazyColumn(Modifier.fillMaxSize(), state = list, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        items(sentences.size) { i ->
            Text(sentences[i], style = Theme[typography][body], color = Theme[colors][textColor], modifier = Modifier.padding(horizontal = 24.dp))
        }
        item {
            if (pending > 0) {
                Text(
                    stringResource(Res.string.port2_live_notes_pending),
                    style = Theme[typography][caption],
                    color = Theme[colors][textTertiary],
                    modifier = Modifier.padding(horizontal = 24.dp, vertical = 4.dp),
                )
            }
        }
    }
}

/** Nothing in this part yet: a quiet moon and what will appear here, centred. */
@Composable
private fun Empty(words: String) {
    Column(
        Modifier.fillMaxSize().padding(horizontal = 24.dp, vertical = 24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        MoonOrb(44.dp, MoonOrbState.Idle, Modifier.padding(top = 12.dp))
        Text(
            words,
            style = Theme[typography][bodySmall],
            color = Theme[colors][textTertiary],
            textAlign = androidx.compose.ui.text.style.TextAlign.Center,
            modifier = Modifier.widthIn(max = 320.dp),
        )
    }
}

/** The clock, ticking each second while [running]. */
@Composable
private fun produceNow(running: Boolean) = androidx.compose.runtime.produceState(Clock.System.now().toEpochMilliseconds(), running) {
    value = Clock.System.now().toEpochMilliseconds()
    while (running) {
        delay(1_000)
        value = Clock.System.now().toEpochMilliseconds()
    }
}

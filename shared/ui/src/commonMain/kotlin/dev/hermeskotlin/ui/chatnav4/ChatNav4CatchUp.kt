package dev.hermeskotlin.ui.chatnav4

import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import com.composables.icons.lucide.ArrowRight
import com.composables.icons.lucide.Check
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.MailOpen
import com.composables.icons.lucide.MessageCircleQuestion
import com.composables.icons.lucide.Undo2
import com.composeunstyled.Text
import com.composeunstyled.theme.Theme
import dev.hermeskotlin.core.sessions.SessionSummary
import dev.hermeskotlin.designsystem.*
import dev.hermeskotlin.designsystem.components.*
import dev.hermeskotlin.ui.resources.*
import dev.hermeskotlin.ui.sessions.RowStatus
import dev.hermeskotlin.ui.sessions.shortAge
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.stringResource
import kotlin.math.abs
import kotlin.math.roundToInt

/*
 * Catch-up (chatnav4, R4-2-11): the chats waiting on the user or with a reply not yet read, dealt one card at a time;
 * swipe right (or Mark as read) to read and dismiss one, swipe left (Keep unread) to leave it, Undo brings the last card
 * back. The idea is hermes-mobile-app's catch-up screen (no licence: written afresh from what it does).
 */

/** What was done with a card, so Undo can take it back. */
enum class CatchUpVerdict { Read, Kept }

/**
 * The cards to go through and where the user is in them. [cards] are fixed when the deck is dealt, so a chat
 * marked read doesn't reshuffle what's left.
 */
data class CatchUpDeck(
    val cards: List<SessionSummary> = emptyList(),
    val done: List<Pair<SessionSummary, CatchUpVerdict>> = emptyList(),
) {
    /** The card on top; null once all are through. */
    val top: SessionSummary? get() = cards.getOrNull(done.size)

    /** How many are left, the top one included. */
    val left: Int get() = (cards.size - done.size).coerceAtLeast(0)

    /** Deals with the top card. */
    fun decide(verdict: CatchUpVerdict): CatchUpDeck = top?.let { copy(done = done + (it to verdict)) } ?: this

    /** The last card back on top, and what had been done with it. */
    fun undo(): Pair<CatchUpDeck, Pair<SessionSummary, CatchUpVerdict>?> =
        if (done.isEmpty()) this to null else copy(done = done.dropLast(1)) to done.last()

    companion object {
        /** The chats to catch up on: waiting on the user first, then unread replies, newest first within each. */
        fun deal(rows: List<SessionSummary>, statuses: Map<String, RowStatus>): CatchUpDeck = CatchUpDeck(
            rows.filter { !it.archived && statuses[it.id]?.needsAttention == true }
                .distinctBy { it.id }
                .sortedWith(
                    compareBy<SessionSummary> { if (statuses[it.id]?.waiting != null) 0 else 1 }
                        .thenByDescending { it.activityAt ?: Double.NEGATIVE_INFINITY },
                ),
        )
    }
}

/**
 * The Catch up chip over the chat list (beside the sort chip) shows how many chats wait; tapping it deals them here.
 * Nothing is marked until the user swipes or taps.
 */
@Composable
internal fun CatchUpSheet(
    visible: Boolean,
    rows: List<SessionSummary>,
    statuses: Map<String, RowStatus>,
    onOpen: (SessionSummary) -> Unit,
    onSetUnread: (SessionSummary, Boolean) -> Unit,
    onDismiss: () -> Unit,
) {
    var deck by remember { mutableStateOf(CatchUpDeck()) }
    // Dealt each time it opens, from the list as it is then.
    LaunchedEffect(visible) { if (visible) deck = CatchUpDeck.deal(rows, statuses) }
    BottomSheet(visible = visible, onDismiss = onDismiss) {
        CatchUpDeckView(
            deck = deck,
            statuses = statuses,
            onDecide = { verdict ->
                val card = deck.top ?: return@CatchUpDeckView
                deck = deck.decide(verdict)
                if (verdict == CatchUpVerdict.Read) onSetUnread(card, false)
            },
            onUndo = {
                val (back, last) = deck.undo()
                deck = back
                // A card marked read is unread again; one kept was never changed.
                if (last != null && last.second == CatchUpVerdict.Read) onSetUnread(last.first, true)
            },
            onOpen = { onDismiss(); onOpen(it) },
            onDone = onDismiss,
        )
    }
}

/** The deck as drawn, from plain data (snapshots draw this). */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun CatchUpDeckView(
    deck: CatchUpDeck,
    statuses: Map<String, RowStatus>,
    onDecide: (CatchUpVerdict) -> Unit,
    onUndo: () -> Unit,
    onOpen: (SessionSummary) -> Unit,
    onDone: () -> Unit,
) {
    SheetHeader(
        stringResource(Res.string.port4_chatnav4_catchup_title),
        subtitle = if (deck.left > 0) stringResource(Res.string.port4_chatnav4_catchup_left, deck.left) else null,
    )
    Column(Modifier.fillMaxWidth().padding(horizontal = 18.dp).padding(bottom = 14.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        val top = deck.top
        if (top == null) {
            Text(
                stringResource(if (deck.cards.isEmpty()) Res.string.port4_chatnav4_catchup_none else Res.string.port4_chatnav4_catchup_all_done),
                style = Theme[typography][body],
                color = Theme[colors][textSecondary],
                modifier = Modifier.padding(vertical = 18.dp),
            )
        } else {
            CatchUpCard(top, statuses[top.id], under = deck.left - 1, onDecide = onDecide, onOpen = { onOpen(top) })
            Text(
                stringResource(Res.string.port4_chatnav4_catchup_swipe),
                style = Theme[typography][caption],
                color = Theme[colors][textTertiary],
                modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
                textAlign = TextAlign.Center,
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                Button(stringResource(Res.string.port4_chatnav4_catchup_keep), onClick = { onDecide(CatchUpVerdict.Kept) }, variant = ButtonVariant.Secondary, size = ButtonSize.Small, modifier = Modifier.weight(1f))
                Button(stringResource(Res.string.port4_chatnav4_catchup_read), onClick = { onDecide(CatchUpVerdict.Read) }, size = ButtonSize.Small, leadingIcon = Lucide.Check, modifier = Modifier.weight(1f))
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (deck.done.isNotEmpty()) {
                Button(stringResource(Res.string.port4_chatnav4_catchup_undo), onClick = onUndo, variant = ButtonVariant.Ghost, size = ButtonSize.Small, leadingIcon = Lucide.Undo2)
            }
            Spacer(Modifier.weight(1f))
            Button(stringResource(Res.string.port4_chatnav4_filter_done), onClick = onDone, variant = ButtonVariant.Ghost, size = ButtonSize.Small)
        }
    }
}

/** The top card: drag it right to mark read, left to keep unread; a tap opens the chat. */
@Composable
private fun CatchUpCard(session: SessionSummary, status: RowStatus?, under: Int, onDecide: (CatchUpVerdict) -> Unit, onOpen: () -> Unit) {
    val shape = RoundedCornerShape(Theme[radii][radiusLarge])
    val scope = rememberCoroutineScope()
    val drag = remember(session.id) { Animatable(0f) }
    val readLabel = stringResource(Res.string.port4_chatnav4_catchup_read)
    val keepLabel = stringResource(Res.string.port4_chatnav4_catchup_keep)
    val waiting = status?.waiting
    Box(Modifier.fillMaxWidth()) {
        // The cards still under it, as edges peeking out below.
        if (under > 0) {
            Box(Modifier.matchParentSize().padding(horizontal = 14.dp).offset { IntOffset(0, 10.dp.roundToPx()) }.glass(shape))
        }
        Column(
            Modifier
                .fillMaxWidth()
                .heightIn(min = 170.dp)
                .offset { IntOffset(drag.value.roundToInt(), 0) }
                .rotate(drag.value / 60f)
                // On the ground first: the glass is see-through, and the card under it mustn't show through.
                .background(Theme[colors][background], shape)
                .glass(shape, floating = true)
                .border(1.dp, Theme[colors][if (waiting != null) accentStroke else stroke], shape)
                .pointerInput(session.id) {
                    val throwAt = 110.dp.toPx()
                    detectHorizontalDragGestures(
                        onDragEnd = {
                            val x = drag.value
                            scope.launch {
                                if (abs(x) > throwAt) {
                                    drag.animateTo(if (x > 0) size.width * 1.4f else -size.width * 1.4f)
                                    onDecide(if (x > 0) CatchUpVerdict.Read else CatchUpVerdict.Kept)
                                } else drag.animateTo(0f)
                            }
                        },
                        onDragCancel = { scope.launch { drag.animateTo(0f) } },
                    ) { change, amount ->
                        change.consume()
                        scope.launch { drag.snapTo(drag.value + amount) }
                    }
                }
                .semantics {
                    customActions = listOf(
                        CustomAccessibilityAction(readLabel) { onDecide(CatchUpVerdict.Read); true },
                        CustomAccessibilityAction(keepLabel) { onDecide(CatchUpVerdict.Kept); true },
                    )
                }
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                TintedIcon(
                    if (waiting != null) Lucide.MessageCircleQuestion else Lucide.MailOpen,
                    Theme[colors][if (waiting != null) tintAmber else tintSky],
                    size = TintedIconSize.Small,
                )
                Text(
                    if (waiting != null) waiting.label else stringResource(Res.string.port4_chatnav4_recents_unread),
                    style = Theme[typography][label].copy(fontWeight = FontWeight.SemiBold),
                    color = Theme[colors][if (waiting != null) warning else accentText],
                    modifier = Modifier.weight(1f),
                    maxLines = 1,
                )
                Text(shortAge(session.activityAt), style = Theme[typography][caption], color = Theme[colors][textTertiary], maxLines = 1)
            }
            Text(session.displayTitle, style = Theme[typography][heading], color = Theme[colors][text], maxLines = 2, overflow = TextOverflow.Ellipsis)
            val said = (session.snippet ?: session.preview)?.replace('\n', ' ')?.trim()?.takeIf { it.isNotEmpty() }
            if (said != null) Text(said, style = Theme[typography][bodySmall], color = Theme[colors][textSecondary], maxLines = 4, overflow = TextOverflow.Ellipsis)
            Spacer(Modifier.heightIn(min = 2.dp))
            Button(stringResource(Res.string.port4_chatnav4_catchup_open), onClick = onOpen, variant = ButtonVariant.Ghost, size = ButtonSize.Small, trailingIcon = Lucide.ArrowRight)
        }
    }
}

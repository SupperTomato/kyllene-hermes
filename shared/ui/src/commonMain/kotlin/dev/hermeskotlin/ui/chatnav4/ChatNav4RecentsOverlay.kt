package dev.hermeskotlin.ui.chatnav4

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import com.composables.icons.lucide.Clock
import com.composables.icons.lucide.Loader
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.Mail
import com.composables.icons.lucide.MessageCircleQuestion
import com.composables.icons.lucide.MessageSquare
import com.composables.icons.lucide.RefreshCw
import com.composables.icons.lucide.X
import com.composeunstyled.Text
import com.composeunstyled.theme.Theme
import dev.hermeskotlin.core.sessions.SessionSummary
import dev.hermeskotlin.designsystem.*
import dev.hermeskotlin.designsystem.components.*
import dev.hermeskotlin.designsystem.components.tintedIconColors
import dev.hermeskotlin.ui.PlatformBackHandler
import dev.hermeskotlin.ui.resources.*
import dev.hermeskotlin.ui.sessions.shortAge
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.stringResource

/** The recents switcher's cards while [host] says they show, over the transcript; live while shown. */
@Composable
internal fun ChatNav4RecentsLayer(host: ChatNav4Host, top: Dp, bottom: Dp) {
    if (!host.recentsShown) return
    val tick by host.changes.collectAsState(null)
    val cards = remember(tick, host) { host.recents() }
    PlatformBackHandler(enabled = true) { host.recentsShown = false }
    RecentsCards(
        cards = cards,
        openId = host.openId,
        top = top,
        bottom = bottom,
        onOpen = { session ->
            host.recentsShown = false
            if (session.id != host.openId) host.open(session)
        },
        onRefresh = host.refresh,
        onClose = { host.recentsShown = false },
    )
}

/** The words and mark of each kind of card. */
private data class KindLook(val words: StringResource?, val icon: ImageVector)

private fun lookOf(kind: RecentKind) = when (kind) {
    RecentKind.Waiting -> KindLook(Res.string.port4_chatnav4_recents_waiting, Lucide.MessageCircleQuestion)
    RecentKind.Running -> KindLook(Res.string.port4_chatnav4_recents_running, Lucide.Loader)
    RecentKind.Unread -> KindLook(Res.string.port4_chatnav4_recents_unread, Lucide.Mail)
    RecentKind.Recent -> KindLook(null, Lucide.MessageSquare)
}

/**
 * The recent chats as a stack of glass cards over a dimmed chat: what needs the user first, then what's running,
 * unread, and the rest; the open one marked. A tap opens one; pulling the stack down past its top reads the list again.
 */
@Composable
internal fun RecentsCards(
    cards: List<RecentCard>,
    openId: String?,
    top: Dp,
    bottom: Dp,
    onOpen: (SessionSummary) -> Unit,
    onRefresh: () -> Unit,
    onClose: () -> Unit,
) {
    val pulled = remember { mutableFloatStateOf(0f) }
    val pull = remember(onRefresh) {
        object : NestedScrollConnection {
            override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
                // Only what the list couldn't take at its top counts toward a pull.
                if (source == NestedScrollSource.UserInput && available.y > 0f) pulled.floatValue += available.y
                return Offset.Zero
            }

            override suspend fun onPreFling(available: Velocity): Velocity {
                if (pulled.floatValue > PULL_TO_REFRESH_PX) onRefresh()
                pulled.floatValue = 0f
                return Velocity.Zero
            }
        }
    }
    // The chat behind goes: its lines showing through the cards made them hard to read.
    val scrim = Theme[colors][background]
    Box(
        Modifier
            .fillMaxSize()
            .background(scrim)
            // A tap beside the cards closes them.
            .clickable(remember { MutableInteractionSource() }, indication = null, onClick = onClose),
        contentAlignment = Alignment.TopCenter,
    ) {
        Column(Modifier.widthIn(max = 560.dp).fillMaxSize().padding(top = top)) {
            Row(Modifier.fillMaxWidth().padding(start = 24.dp, end = 8.dp, top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(stringResource(Res.string.port4_chatnav4_recents_title), style = Theme[typography][heading], color = Theme[colors][text], maxLines = 1)
                    Text(stringResource(Res.string.port4_chatnav4_recents_hint), style = Theme[typography][caption], color = Theme[colors][textTertiary], maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                IconButton(Lucide.RefreshCw, contentDescription = stringResource(Res.string.port4_chatnav4_recents_refresh), onClick = onRefresh)
                IconButton(Lucide.X, contentDescription = stringResource(Res.string.port4_chatnav4_recents_close), onClick = onClose)
            }
            if (cards.isEmpty()) {
                Text(
                    stringResource(Res.string.port4_chatnav4_recents_none),
                    style = Theme[typography][bodySmall],
                    color = Theme[colors][textSecondary],
                    modifier = Modifier.padding(20.dp),
                )
            } else {
                LazyColumn(
                    Modifier.fillMaxWidth().weight(1f).nestedScroll(pull),
                    contentPadding = PaddingValues(start = 12.dp, end = 12.dp, top = 8.dp, bottom = bottom + 12.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    items(cards, key = { it.session.id }) { card -> RecentCardRow(card, open = card.session.id == openId, onClick = { onOpen(card.session) }) }
                }
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun RecentCardRow(card: RecentCard, open: Boolean, onClick: () -> Unit) {
    val look = lookOf(card.kind)
    val shape = RoundedCornerShape(Theme[radii][radiusLarge])
    val tint = Theme[colors][
        when (card.kind) {
            RecentKind.Waiting -> tintAmber
            RecentKind.Running -> tintMint
            RecentKind.Unread -> tintSky
            RecentKind.Recent -> tintSilver
        },
    ]
    val kindWords = look.words?.let { stringResource(it) }
    // Each kind's line in its own ink: unread in the sky tint's ink, so it can't pass for the amber of "Needs you".
    val night = Theme[colors][background].luminance() < 0.5f
    val lineInk = when (card.kind) {
        RecentKind.Waiting -> Theme[colors][warning]
        RecentKind.Running -> Theme[colors][success]
        RecentKind.Unread -> tintedIconColors(Theme[colors][tintSky], night, Theme[colors][text], Theme[colors][surface2]).second
        RecentKind.Recent -> Theme[colors][textSecondary]
    }
    val openWords = stringResource(Res.string.port4_chatnav4_recents_open_now)
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = 68.dp)
            // The open one: a raised neutral fill and a strong outline, apart from the amber of "Needs you".
            .glass(shape, color = Theme[colors][if (open) surface3 else surface])
            .then(if (open) Modifier.border(2.dp, Theme[colors][textSecondary], shape) else Modifier)
            .clip(shape)
            .handCursor()
            .clickable(onClickLabel = card.session.displayTitle, onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 10.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        TintedIcon(look.icon, tint, size = TintedIconSize.Medium)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    card.session.displayTitle,
                    style = Theme[typography][body].copy(fontWeight = FontWeight.SemiBold),
                    color = Theme[colors][text],
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                Text(shortAge(card.session.activityAt), style = Theme[typography][caption], color = Theme[colors][textTertiary], maxLines = 1)
            }
            val line = listOfNotNull(
                if (open) openWords else null,
                kindWords,
                card.session.preview?.replace('\n', ' ')?.trim()?.takeIf { it.isNotEmpty() },
            ).joinToString(" \u00B7 ")
            if (line.isNotEmpty()) {
                Text(
                    line,
                    style = Theme[typography][bodySmall],
                    color = lineInk,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.semantics { contentDescription = line },
                )
            }
        }
    }
}

/** How far the stack is pulled down past its top before letting go reads the list again, in px. */
private const val PULL_TO_REFRESH_PX = 180f

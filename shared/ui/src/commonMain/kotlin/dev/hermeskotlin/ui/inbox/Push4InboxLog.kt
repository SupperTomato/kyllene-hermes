package dev.hermeskotlin.ui.inbox

import com.composeunstyled.UnstyledIcon
import androidx.compose.foundation.layout.size
import androidx.compose.ui.text.font.FontWeight
import dev.hermeskotlin.designsystem.components.DecisionButtons
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.composables.icons.lucide.Bell
import com.composables.icons.lucide.CalendarClock
import com.composables.icons.lucide.Check
import com.composables.icons.lucide.MessageSquareReply
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.Phone
import com.composables.icons.lucide.ShieldAlert
import com.composables.icons.lucide.SquareTerminal
import com.composables.icons.lucide.Trash2
import com.composables.icons.lucide.X
import com.composeunstyled.Text
import com.composeunstyled.theme.Theme
import dev.hermeskotlin.core.push4.Push4LogEntry
import dev.hermeskotlin.core.push4.Push4OutsideApproval
import dev.hermeskotlin.core.push4.push4Proposals
import dev.hermeskotlin.designsystem.*
import dev.hermeskotlin.designsystem.components.Button
import dev.hermeskotlin.designsystem.components.ButtonSize
import dev.hermeskotlin.designsystem.components.ButtonVariant
import dev.hermeskotlin.designsystem.components.IconButton
import dev.hermeskotlin.designsystem.components.glass
import dev.hermeskotlin.ui.components.TimeWords
import dev.hermeskotlin.ui.components.messageTime
import dev.hermeskotlin.ui.components.uses24HourClock
import dev.hermeskotlin.ui.resources.*
import dev.hermeskotlin.ui.sessions.SubpageHeader
import org.jetbrains.compose.resources.stringResource

/** The push log's icon for an entry of [kind]. */
private fun push4KindIcon(kind: String) = when (kind) {
    "approval", "clarify", "input", "sudo", "secret" -> Lucide.ShieldAlert
    "cron_run", "delivery" -> Lucide.CalendarClock
    "phone_call" -> Lucide.Phone
    "bot_message", "reply" -> Lucide.MessageSquareReply
    else -> Lucide.Bell
}

/**
 * The Inbox's push log ([158]): every push this phone accepted, newest first, and one read in full with Open chat and,
 * for a `[proposal:N]` marker, Approve and Deny. Kept on the phone only; Clear empties it.
 */
@Composable
internal fun Push4PushLogView(
    entries: List<Push4LogEntry>,
    proposals: Boolean,
    onBack: () -> Unit,
    onClear: () -> Unit,
    onOpenChat: (Push4LogEntry) -> Unit,
    onProposal: (Push4LogEntry, Int, Boolean) -> Unit,
) {
    var open by remember { mutableStateOf<Push4LogEntry?>(null) }
    val shown = open?.let { o -> entries.firstOrNull { it.id == o.id } ?: o }
    if (shown != null) {
        Push4PushLogEntryView(shown, proposals, onBack = { open = null }, onOpenChat = onOpenChat, onProposal = onProposal)
        return
    }
    SubpageHeader(
        stringResource(Res.string.port4_push4_log_title),
        onBack = onBack,
        subtitle = stringResource(Res.string.port4_push4_log_subtitle, entries.size),
    ) {
        if (entries.isNotEmpty()) IconButton(Lucide.Trash2, contentDescription = stringResource(Res.string.port4_push4_log_clear), onClick = onClear)
    }
    if (entries.isEmpty()) {
        LunaFeedEmpty(stringResource(Res.string.port4_push4_log_empty), stringResource(Res.string.port4_push4_log_empty_detail), icon = Lucide.Bell)
        return
    }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(start = LunaFeedEdge, end = LunaFeedEdge, top = 4.dp, bottom = 16.dp)) {
        itemsIndexed(entries, key = { _, e -> e.id }) { index, entry ->
            LunaFeedGroupRow(first = index == 0, last = index == entries.lastIndex) {
                LunaFeedRow(
                    headline = entry.title.ifBlank { entry.bot?.let(::push4BotLabel) ?: stringResource(Res.string.port4_push4_log_untitled) },
                    detail = entry.text.lunaRowPreview(),
                    icon = push4KindIcon(entry.kind),
                    tint = lunaFeedTint(entry.bot ?: entry.kind),
                    modifier = Modifier.background(Theme[colors][surface]),
                    time = listOfNotNull(entry.bot?.let(::push4BotLabel), messageTime(entry.at.toDouble(), uses24HourClock())).joinToString(" · "),
                    unread = false,
                    unreadLabel = "",
                    onClick = { open = entry },
                    onClickLabel = stringResource(Res.string.port4_push4_log_read),
                    detailLines = 2,
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Push4PushLogEntryView(
    entry: Push4LogEntry,
    proposals: Boolean,
    onBack: () -> Unit,
    onOpenChat: (Push4LogEntry) -> Unit,
    onProposal: (Push4LogEntry, Int, Boolean) -> Unit,
) {
    SubpageHeader(
        entry.title.ifBlank { entry.bot?.let(::push4BotLabel) ?: stringResource(Res.string.port4_push4_log_untitled) },
        onBack = onBack,
        subtitle = listOfNotNull(entry.bot?.let(::push4BotLabel), messageTime(entry.at.toDouble(), uses24HourClock())).joinToString(" · "),
    )
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Box(Modifier.fillMaxWidth().glass(RoundedCornerShape(Theme[radii][radiusLarge])).padding(16.dp)) {
            Text(entry.text.ifBlank { stringResource(Res.string.port4_push4_log_no_text) }, style = Theme[typography][body], color = Theme[colors][text])
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (entry.session != null) {
                Button(stringResource(Res.string.port4_push4_log_open_chat), onClick = { onOpenChat(entry) }, variant = ButtonVariant.Secondary, size = ButtonSize.Small, leadingIcon = Lucide.MessageSquareReply)
            }
            if (proposals && entry.session != null) {
                push4Proposals(entry.text).forEach { number ->
                    Push4ApprovalButtons(
                        allow = stringResource(Res.string.port4_push4_proposal_approve, number),
                        deny = stringResource(Res.string.port4_push4_proposal_deny, number),
                        onAllow = { onProposal(entry, number, true) },
                        onDeny = { onProposal(entry, number, false) },
                    )
                }
            }
        }
    }
}

/**
 * Approvals a script on the gateway's computer or a terminal session asks (A16, R3-32-8, luna-approvals), each with
 * Allow and Deny, above the Inbox's reports while they wait. The app is open and so unlocked: answering here is as
 * safe as answering an approval card in a chat.
 */
@Composable
internal fun Push4OutsideApprovals(requests: List<Push4OutsideApproval>, onAnswer: (Push4OutsideApproval, Boolean) -> Unit) {
    if (requests.isEmpty()) return
    Column(Modifier.fillMaxWidth().padding(horizontal = LunaFeedEdge, vertical = 6.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        requests.forEach { request ->
            Column(
                Modifier.fillMaxWidth().glass(RoundedCornerShape(Theme[radii][radiusLarge])).padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                // Who asks and when heads the card in plain ink; the warning amber stays the banner's (Push4InboxProfileErrors).
                val time = request.createdAt.takeIf { it.isFinite() && it > 0 }?.let { messageTime(it, uses24HourClock()) }
                val kind = stringResource(if (request.fromTerminal) Res.string.port4_push4_outside_from_cli else Res.string.port4_push4_outside_from_script)
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                    request.profile?.let { bot -> Push4BotFace(bot, 30.dp) }
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                request.profile?.let { push4BotLabel(it) } ?: kind,
                                style = Theme[typography][label].copy(fontWeight = FontWeight.SemiBold),
                                color = Theme[colors][text],
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f),
                            )
                            if (!time.isNullOrBlank()) Text(time, style = Theme[typography][label], color = Theme[colors][textSecondary])
                        }
                        // The kind under a named bot; without one it is the heading already.
                        if (request.profile != null) Row(horizontalArrangement = Arrangement.spacedBy(5.dp), verticalAlignment = Alignment.CenterVertically) {
                            UnstyledIcon(
                                if (request.fromTerminal) Lucide.SquareTerminal else Lucide.ShieldAlert,
                                contentDescription = null,
                                tint = Theme[colors][textSecondary],
                                modifier = Modifier.size(14.dp),
                            )
                            Text(
                                kind,
                                style = Theme[typography][caption],
                                color = Theme[colors][textSecondary],
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
                if (request.detail.isNotBlank()) {
                    Text(request.detail, style = Theme[typography][body].copy(fontWeight = FontWeight.SemiBold), color = Theme[colors][text])
                }
                // The command in full, wrapped on a well: never cut short.
                Text(
                    request.title,
                    style = Theme[typography][bodySmall].copy(fontFamily = Theme[typography][code].fontFamily),
                    color = Theme[colors][text],
                    modifier = Modifier.fillMaxWidth()
                        .background(Theme[colors][well], RoundedCornerShape(Theme[radii][radiusMedium]))
                        .padding(horizontal = 10.dp, vertical = 8.dp),
                )
                Push4ApprovalButtons(
                    allow = stringResource(Res.string.port4_push4_outside_allow),
                    deny = stringResource(Res.string.port4_push4_outside_deny),
                    onAllow = { onAnswer(request, true) },
                    onDeny = { onAnswer(request, false) },
                )
            }
        }
    }
}

/** An approval gives both choices the same prominence and a separate touch target: the design system's decision pair. */
@Composable
private fun Push4ApprovalButtons(allow: String, deny: String, onAllow: () -> Unit, onDeny: () -> Unit) {
    DecisionButtons(
        safe = deny,
        onSafe = onDeny,
        confirm = allow,
        onConfirm = onAllow,
        modifier = Modifier.padding(top = 4.dp),
        safeIcon = Lucide.X,
        confirmIcon = Lucide.Check,
    )
}

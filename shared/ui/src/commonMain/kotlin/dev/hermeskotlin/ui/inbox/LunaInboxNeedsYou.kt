package dev.hermeskotlin.ui.inbox

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.composables.icons.lucide.Check
import com.composables.icons.lucide.ChevronDown
import com.composables.icons.lucide.ChevronUp
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.MessageCircleQuestion
import com.composables.icons.lucide.ShieldAlert
import com.composeunstyled.Text
import com.composeunstyled.theme.Theme
import dev.hermeskotlin.core.approvals3.Approvals3Requests
import dev.hermeskotlin.core.approvals3.Approvals3Waiting
import dev.hermeskotlin.core.chat.ApprovalChoice
import dev.hermeskotlin.core.chat.ChatHost
import dev.hermeskotlin.core.chat.SessionWatcher
import dev.hermeskotlin.core.chat.InputAnswers
import dev.hermeskotlin.core.chat.InputRequest
import dev.hermeskotlin.designsystem.*
import dev.hermeskotlin.designsystem.components.*
import dev.hermeskotlin.ui.LocalAppSettings
import dev.hermeskotlin.ui.approvals3.Approvals3SlideToApprove
import dev.hermeskotlin.ui.approvals3.approvals3Koin
import dev.hermeskotlin.ui.approvals3.rememberApprovals3Allow
import dev.hermeskotlin.ui.resources.*
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.stringResource
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height

/** One request waiting on the user, as the Inbox's Needs you shows it: an approval's command, or a question. */
internal data class LunaNeedsYouItem(
    val id: String,
    val chatTitle: String,
    val chatId: String?,
    val profile: String?,
    val approval: Boolean,
    /** The command an approval would run, when it names one. */
    val command: String? = null,
    /** What the approval is for, or the question asked. */
    val detail: String? = null,
) {
    companion object {
        /** [waiting] as a card, or null for a request the Inbox doesn't answer (a password stays in its chat). */
        fun of(waiting: Approvals3Waiting): LunaNeedsYouItem? = when (val r = waiting.request) {
            is InputRequest.Approval -> LunaNeedsYouItem(
                r.id, waiting.title, waiting.chatId, waiting.profile, approval = true,
                command = r.command.takeIf { it.isNotBlank() },
                detail = r.description.takeIf { it.isNotBlank() && it != r.command },
            )
            is InputRequest.Clarify -> LunaNeedsYouItem(
                r.id, waiting.title, waiting.chatId, waiting.profile, approval = false,
                detail = r.questions.firstOrNull()?.question?.takeIf { it.isNotBlank() },
            )
            else -> null
        }
    }
}

/**
 * What waits on the user in a chat on this gateway: every approval and question ([Approvals3Requests]), read again
 * whenever the open chat's or a followed chat's requests change. Empty where the app has no chats to watch (previews,
 * tests).
 */
@Composable
internal fun rememberLunaNeedsYouItems(): List<LunaNeedsYouItem> {
    val requests = remember { approvals3Koin<Approvals3Requests>() } ?: return emptyList()
    // What the requests are read from, collected only to read them again when one moves: the open chat's own, and
    // those of the running chats the phone follows.
    val watched = remember { approvals3Koin<SessionWatcher>() }?.chats?.collectAsState()?.value
    val open = remember { approvals3Koin<ChatHost>() }?.session?.collectAsState()?.value
    val openRequests = open?.state?.collectAsState()?.value?.inputRequests
    return remember(watched, open, openRequests) {
        runCatching { requests.waiting().mapNotNull(LunaNeedsYouItem::of) }.getOrDefault(emptyList())
    }
}

/**
 * The top of the Inbox: [items], each a card with the gold Needs you tag under the section's label. An approval is
 * answered on its card (Deny, or Allow once through the same checks as in the chat: the fingerprint and the slider when
 * they're on); a question opens its chat ([onOpenChat] with its id, title and profile).
 */
@Composable
internal fun LunaInboxNeedsYou(items: List<LunaNeedsYouItem>, onOpenChat: (chatId: String, title: String, profile: String?) -> Unit) {
    if (items.isEmpty()) return
    val requests = remember { approvals3Koin<Approvals3Requests>() }
    val allow = rememberApprovals3Allow()
    val scope = rememberCoroutineScope()
    val slide = LocalAppSettings.current.approvals3.slideToApprove
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        // The cards' own gold tag says what they are: no label over them, as in the mockup.
        Spacer(Modifier.height(4.dp))
        for (item in items) {
            var sending by remember(item.id) { mutableStateOf(false) }
            var failed by remember(item.id) { mutableStateOf(false) }
            fun answer(choice: ApprovalChoice) {
                val to = requests ?: return
                allow(choice) {
                    sending = true
                    scope.launch {
                        failed = !to.answer(item.id, InputAnswers.approval(choice))
                        sending = false
                    }
                }
            }
            LunaNeedsYouCard(
                item,
                sending = sending,
                failed = failed,
                slide = slide,
                onDeny = { answer(ApprovalChoice.Deny) },
                onAllow = { answer(ApprovalChoice.Once) },
                onOpen = item.chatId?.let { id -> { onOpenChat(id, item.chatTitle, item.profile) } },
            )
        }
    }
}

/**
 * A Needs-you card (the mockup's): the gold tag, what Hermes wants, the command in a well, the chat it's in, and the
 * answer buttons, Deny and the gold Allow once. A question has Answer instead, which opens its chat ([onOpen]).
 */
@Composable
internal fun LunaNeedsYouCard(
    item: LunaNeedsYouItem,
    onDeny: () -> Unit,
    onAllow: () -> Unit,
    onOpen: (() -> Unit)?,
    modifier: Modifier = Modifier,
    sending: Boolean = false,
    failed: Boolean = false,
    slide: Boolean = false,
) {
    val openLabel = stringResource(Res.string.luna_inbox_open_chat)
    Surface(modifier.fillMaxWidth()) {
        Column(
            Modifier
                .fillMaxWidth()
                .then(if (onOpen != null) Modifier.clickable(onClickLabel = openLabel, role = Role.Button, onClick = onOpen) else Modifier)
                .padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Tag(
                    stringResource(Res.string.luna_inbox_needs_you),
                    gold = true,
                    icon = if (item.approval) Lucide.ShieldAlert else Lucide.MessageCircleQuestion,
                )
            }
            Text(
                stringResource(if (item.approval) Res.string.luna_inbox_wants_to_run else Res.string.luna_inbox_has_question),
                style = Theme[typography][body].copy(fontWeight = FontWeight.SemiBold),
                color = Theme[colors][text],
            )
            item.command?.let { command ->
                val shape = RoundedCornerShape(Theme[radii][radiusMedium])
                var expanded by rememberSaveable(item.id, command) { mutableStateOf(false) }
                var overflows by remember(command) { mutableStateOf(false) }
                BasicText(
                    command,
                    style = Theme[typography][code].copy(color = Theme[colors][text]),
                    maxLines = if (expanded) Int.MAX_VALUE else 4,
                    overflow = TextOverflow.Ellipsis,
                    onTextLayout = { if (!expanded) overflows = it.hasVisualOverflow },
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(Theme[colors][well], shape)
                        .border(1.dp, Theme[colors][stroke], shape)
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                )
                if (expanded || overflows) {
                    Button(
                        stringResource(if (expanded) Res.string.chat_show_less else Res.string.chat_approval_full_command),
                        onClick = { expanded = !expanded },
                        variant = ButtonVariant.Ghost,
                        size = ButtonSize.Small,
                        leadingIcon = if (expanded) Lucide.ChevronUp else Lucide.ChevronDown,
                    )
                }
            }
            item.detail?.let { Text(it, style = Theme[typography][bodySmall], color = Theme[colors][textSecondary], maxLines = 4, overflow = TextOverflow.Ellipsis) }
            if (item.chatTitle.isNotBlank()) {
                Text(
                    listOfNotNull(stringResource(Res.string.luna_inbox_in_chat, item.chatTitle), item.profile).joinToString(" \u00b7 "),
                    style = Theme[typography][caption],
                    color = Theme[colors][textTertiary],
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            when {
                !item.approval -> if (onOpen != null) {
                    Button(stringResource(Res.string.luna_inbox_answer), onClick = onOpen, modifier = Modifier.fillMaxWidth())
                }
                slide -> {
                    Approvals3SlideToApprove(enabled = !sending, onApprove = onAllow)
                    Button(stringResource(Res.string.common_deny), onClick = onDeny, variant = ButtonVariant.Secondary, enabled = !sending, modifier = Modifier.fillMaxWidth())
                }
                else -> Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Button(stringResource(Res.string.common_deny), onClick = onDeny, variant = ButtonVariant.Secondary, enabled = !sending, modifier = Modifier.weight(1f))
                    Button(
                        stringResource(Res.string.chat_approval_once),
                        onClick = onAllow,
                        enabled = !sending,
                        loading = sending,
                        leadingIcon = Lucide.Check,
                        modifier = Modifier.weight(1.35f),
                    )
                }
            }
            if (failed) Text(stringResource(Res.string.approvals3_board_failed), style = Theme[typography][caption], color = Theme[colors][warning])
        }
    }
}

package dev.hermeskotlin.ui.approvals3

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.clearText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.composables.icons.lucide.CircleStop
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.Send
import com.composeunstyled.Text
import com.composeunstyled.theme.Theme
import dev.hermeskotlin.core.approvals3.Approvals3Requests
import dev.hermeskotlin.core.approvals3.EmergencyStopGatewayOps
import dev.hermeskotlin.core.bots.Bot
import dev.hermeskotlin.core.bots.BotsApi
import dev.hermeskotlin.core.chat.ApprovalChoice
import dev.hermeskotlin.core.chat.AttentionTracker
import dev.hermeskotlin.core.chat.InputAnswers
import dev.hermeskotlin.core.chat.InputRequest
import dev.hermeskotlin.designsystem.*
import dev.hermeskotlin.designsystem.components.*
import dev.hermeskotlin.ui.LocalAppSettings
import dev.hermeskotlin.ui.bots.NeedsYou
import dev.hermeskotlin.ui.resources.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.stringResource

/**
 * Under a Needs-you card for an approval: the command, its countdown and Deny / Allow once on the card itself (Allow
 * once through the same checks as in the chat: the fingerprint and the slider when they're on). "Allow for this chat"
 * and "Always allow" stay in the chat. Nothing for anything else, or when the request isn't one this phone can answer.
 */
@Composable
internal fun Approvals3NeedsYouActions(item: NeedsYou) {
    if (item !is NeedsYou.Answer) return
    val attention = remember { approvals3Koin<AttentionTracker>() } ?: return
    val requests = remember { approvals3Koin<Approvals3Requests>() } ?: return
    val byChat by attention.requestsByChat.collectAsState()
    val chat = item.bot.canonicalSession
    val request = listOfNotNull(chat?.openId, chat?.id).firstNotNullOfOrNull(byChat::get) as? InputRequest.Approval ?: return
    val allow = rememberApprovals3Allow()
    val scope = rememberCoroutineScope()
    var sending by remember(request.id) { mutableStateOf(false) }
    var failed by remember(request.id) { mutableStateOf(false) }
    fun answer(choice: ApprovalChoice) = allow(choice) {
        sending = true
        scope.launch {
            failed = !requests.answer(request.id, InputAnswers.approval(choice))
            sending = false
        }
    }
    Column(
        Modifier.fillMaxWidth().padding(start = 49.dp, end = 10.dp, bottom = 8.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        if (request.command.isNotBlank()) {
            Text(
                request.command,
                style = Theme[typography][code],
                color = Theme[colors][textSecondary],
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.clip(RoundedCornerShape(6.dp)).background(Theme[colors][surface3]).padding(horizontal = 8.dp, vertical = 4.dp),
            )
        }
        Approvals3Countdown(request)
        if (LocalAppSettings.current.approvals3.slideToApprove) {
            Approvals3SlideToApprove(enabled = !sending, onApprove = { answer(ApprovalChoice.Once) })
            Button(stringResource(Res.string.common_deny), onClick = { answer(ApprovalChoice.Deny) }, variant = ButtonVariant.Outline, size = ButtonSize.Small, enabled = !sending)
        } else {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(stringResource(Res.string.common_deny), onClick = { answer(ApprovalChoice.Deny) }, variant = ButtonVariant.Outline, size = ButtonSize.Small, enabled = !sending)
                Button(stringResource(Res.string.chat_approval_once), onClick = { answer(ApprovalChoice.Once) }, variant = ButtonVariant.Inverse, size = ButtonSize.Small, enabled = !sending)
            }
        }
        if (failed) Text(stringResource(Res.string.approvals3_board_failed), style = Theme[typography][caption], color = Theme[colors][warning])
    }
}

/**
 * Above the roster's Needs-you cards: the bots working now, each with Stop, and a quick brief to send a bot a task
 * without opening its chat. [bots] are the roster's shown bots; [running] those with a turn going (by profile name);
 * [needing] those already on a Needs-you card.
 */
@Composable
internal fun Approvals3Board(bots: List<Bot>, running: Set<String>, needing: Set<String>) {
    val working = bots.filter { it.name in running && it.name !in needing }
    val ops = remember { approvals3Koin<EmergencyStopGatewayOps>() }
    val api = remember { approvals3Koin<BotsApi>() }
    val scope = rememberCoroutineScope()
    Column(Modifier.fillMaxWidth().padding(bottom = 8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        if (working.isNotEmpty() && ops != null) {
            Text(stringResource(Res.string.approvals3_board_working), style = Theme[typography][caption], color = Theme[colors][textTertiary], modifier = Modifier.padding(horizontal = 10.dp))
            for (bot in working) {
                var stopping by remember(bot.name) { mutableStateOf(false) }
                Row(Modifier.fillMaxWidth().padding(horizontal = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        stringResource(Res.string.approvals3_board_bot_working, bot.label),
                        style = Theme[typography][bodySmall].copy(fontWeight = FontWeight.Medium),
                        color = Theme[colors][text],
                        modifier = Modifier.weight(1f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Button(
                        stringResource(Res.string.approvals3_board_stop),
                        onClick = {
                            stopping = true
                            scope.launch {
                                val ids = listOfNotNull(bot.canonicalSession?.openId, bot.canonicalSession?.id, bot.lastSession?.openId, bot.lastSession?.id)
                                ops.stopChat(ids)
                                stopping = false
                            }
                        },
                        variant = ButtonVariant.Ghost,
                        size = ButtonSize.Small,
                        leadingIcon = Lucide.CircleStop,
                        loading = stopping,
                        accessibleLabel = stringResource(Res.string.approvals3_board_stop_spoken, bot.label),
                    )
                }
            }
        }
        if (api != null && bots.isNotEmpty()) Approvals3QuickBrief(bots, api)
    }
}

/** A task for any bot, typed here and sent to its Bot Chat; its answer comes as the bot's usual message. */
@Composable
private fun Approvals3QuickBrief(bots: List<Bot>, api: BotsApi) {
    var open by remember { mutableStateOf(false) }
    var target by remember { mutableStateOf<String?>(null) }
    var result by remember { mutableStateOf<Boolean?>(null) }
    var sending by remember { mutableStateOf(false) }
    val typed = remember { TextFieldState() }
    val scope = rememberCoroutineScope()
    if (!open) {
        Button(stringResource(Res.string.approvals3_brief_open), onClick = { open = true }, variant = ButtonVariant.Ghost, size = ButtonSize.Small, leadingIcon = Lucide.Send)
        return
    }
    Column(Modifier.fillMaxWidth().padding(horizontal = 10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            for (bot in bots) Chip(bot.label, selected = target == bot.name, onClick = { target = bot.name })
        }
        TextField(state = typed, placeholder = stringResource(Res.string.approvals3_brief_hint), singleLine = false, maxLines = 4)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            Button(stringResource(Res.string.common_cancel), onClick = { open = false; typed.clearText() }, variant = ButtonVariant.Ghost, size = ButtonSize.Small)
            Button(
                stringResource(Res.string.approvals3_brief_send),
                enabled = target != null && typed.text.isNotBlank() && !sending,
                loading = sending,
                size = ButtonSize.Small,
                onClick = {
                    val bot = bots.firstOrNull { it.name == target } ?: return@Button
                    val text = typed.text.toString().trim()
                    sending = true
                    scope.launch {
                        result = try {
                            val chat = bot.canonicalSession?.id ?: api.startBotChat(bot.name)
                            api.sendToBot(bot.name, chat, text)
                            true
                        } catch (e: CancellationException) {
                            throw e
                        } catch (_: Exception) {
                            false
                        }
                        sending = false
                        if (result == true) typed.clearText()
                    }
                },
            )
        }
        result?.let {
            Text(
                stringResource(if (it) Res.string.approvals3_brief_sent else Res.string.approvals3_brief_failed),
                style = Theme[typography][caption],
                color = Theme[colors][if (it) textTertiary else warning],
            )
        }
    }
}

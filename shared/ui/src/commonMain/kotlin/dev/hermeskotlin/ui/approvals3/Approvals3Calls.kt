package dev.hermeskotlin.ui.approvals3

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.PhoneCall
import com.composeunstyled.Text
import com.composeunstyled.UnstyledIcon
import com.composeunstyled.theme.Theme
import dev.hermeskotlin.core.approvals3.AgentCallDeclineNote
import dev.hermeskotlin.core.approvals3.AgentCallRingMe
import dev.hermeskotlin.core.chat.ChatHost
import dev.hermeskotlin.core.phone.PhoneTool
import dev.hermeskotlin.core.phone.enabledPhoneTools
import dev.hermeskotlin.core.voice.LiveCallEndReason
import dev.hermeskotlin.core.voice.LiveCallSummary
import dev.hermeskotlin.designsystem.*
import dev.hermeskotlin.designsystem.components.*
import dev.hermeskotlin.ui.LocalAppSettings
import dev.hermeskotlin.ui.resources.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.stringResource

/**
 * On the incoming-call screen, above Decline and Answer: decline with a quick note (Busy, Outside, Let's text) or, once
 * the phone is unlocked ([typed]), a typed one-line note. The note goes to the agent, so it can carry on by text.
 */
@Composable
fun Approvals3DeclineNotes(typed: Boolean, onDecline: (String) -> Unit) {
    var open by remember { mutableStateOf(false) }
    if (!open) {
        Button(stringResource(Res.string.approvals3_decline_note), onClick = { open = true }, variant = ButtonVariant.Ghost, size = ButtonSize.Small)
        return
    }
    val labels = mapOf(
        "busy" to stringResource(Res.string.approvals3_decline_busy),
        "outside" to stringResource(Res.string.approvals3_decline_outside),
        "text" to stringResource(Res.string.approvals3_decline_text),
    )
    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            for ((key, note) in AgentCallDeclineNote.QUICK) {
                Chip(labels[key] ?: note, selected = false, onClick = { onDecline(note) })
            }
        }
        if (typed) {
            val field = remember { TextFieldState() }
            val note = AgentCallDeclineNote.check(field.text.toString())
            TextField(
                state = field,
                placeholder = stringResource(Res.string.approvals3_decline_typed),
                supportingText = stringResource(Res.string.approvals3_decline_left, AgentCallDeclineNote.MAX - field.text.length),
            )
            Button(stringResource(Res.string.approvals3_decline_send), onClick = { note?.let(onDecline) }, enabled = note != null, variant = ButtonVariant.Danger, size = ButtonSize.Small)
        }
    }
}

/**
 * Under the card that ends a live call: "Ring me when it's done", which asks the agent to carry on with what was said
 * and to call this phone back once it's finished. Only after a call that ended as the user meant (hung up, or a
 * goodbye), in a chat whose agent can ring the phone (the call tool is on).
 */
@Composable
internal fun Approvals3RingMe(summary: LiveCallSummary?) {
    summary ?: return
    val settings = LocalAppSettings.current
    val host = remember { approvals3Koin<ChatHost>() } ?: return
    val chat = host.session.value ?: return
    val endedWell = summary.reason == LiveCallEndReason.You || summary.reason == LiveCallEndReason.Goodbye
    val canRing = PhoneTool.CallMe in settings.enabledPhoneTools()
    if (!AgentCallRingMe.canAsk(connected = summary.durationMs > 0, endedNormally = endedWell, agentCanRing = canRing, hasChat = true)) return
    var asked by remember(summary) { mutableStateOf<Boolean?>(null) }
    val scope = rememberCoroutineScope()
    Row(
        Modifier.padding(horizontal = 16.dp, vertical = 4.dp).fillMaxWidth()
            .clip(RoundedCornerShape(12.dp)).background(Theme[colors][surface]).border(1.dp, Theme[colors][stroke], RoundedCornerShape(12.dp))
            .padding(horizontal = 12.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        UnstyledIcon(Lucide.PhoneCall, contentDescription = null, tint = Theme[colors][accentText], modifier = Modifier.size(16.dp))
        Text(
            stringResource(
                when (asked) {
                    true -> Res.string.approvals3_ring_me_asked
                    false -> Res.string.approvals3_ring_me_failed
                    null -> Res.string.approvals3_ring_me_detail
                },
            ),
            style = Theme[typography][bodySmall],
            color = Theme[colors][textSecondary],
            modifier = Modifier.weight(1f),
        )
        if (asked != true) {
            Button(
                stringResource(Res.string.approvals3_ring_me),
                onClick = {
                    // Once: a second tap before the answer doesn't send it twice.
                    asked = true
                    scope.launch {
                        asked = try {
                            chat.send(AgentCallRingMe.TEXT, queue = chat.state.value.running)
                        } catch (e: CancellationException) {
                            throw e
                        } catch (_: Exception) {
                            false
                        }
                    }
                },
                variant = ButtonVariant.Primary,
                size = ButtonSize.Small,
            )
        } else {
            Text(stringResource(Res.string.approvals3_ring_me_done), style = Theme[typography][caption].copy(fontWeight = FontWeight.SemiBold), color = Theme[colors][accentText])
        }
    }
}

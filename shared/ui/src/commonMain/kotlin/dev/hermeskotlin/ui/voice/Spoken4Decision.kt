package dev.hermeskotlin.ui.voice

import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.composeunstyled.Text
import com.composeunstyled.theme.Theme
import dev.hermeskotlin.core.approvals3.Approvals3VoiceCommand
import dev.hermeskotlin.core.approvals3.parseApprovals3Voice
import dev.hermeskotlin.designsystem.*
import dev.hermeskotlin.designsystem.components.*
import dev.hermeskotlin.ui.resources.*
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import org.jetbrains.compose.resources.getString
import org.jetbrains.compose.resources.stringResource

/** A single pending decision bound to the exact request shown on the card. */
class Spoken4Decision internal constructor(val request: String) {
    internal val result = CompletableDeferred<Boolean>()
    fun answer(allow: Boolean) { result.complete(allow) }
}

internal fun spoken4VoiceDecision(words: String): Boolean? = when (parseApprovals3Voice(words)) {
    Approvals3VoiceCommand.Yes -> true
    Approvals3VoiceCommand.No -> false
    else -> when (words.trim().trimEnd('.', '!', '?').lowercase()) {
        "oui", "sí", "si", "sim", "ja", "igen", "是", "确认" -> true
        "non", "não", "nein", "nem", "不", "取消" -> false
        else -> null
    }
}

internal const val SPOKEN4_CONFIRM_MS = 25_000L

internal suspend fun spoken4ConfirmPrompt(): String = runCatching { getString(Res.string.spoken4_ahead_prompt) }
    .getOrElse { "Send this request? Say yes to send it or no to cancel." }

internal fun MutableStateFlow<VoiceChatState>.spoken4Show(decision: Spoken4Decision?) = update { it.copy(spoken4Decision = decision) }

@Composable
internal fun Spoken4DecisionCard(decision: Spoken4Decision?) {
    decision ?: return
    Surface(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(stringResource(Res.string.spoken4_ahead_card), style = Theme[typography][body], color = Theme[colors][text])
            Text(decision.request, modifier = Modifier.heightIn(max = 80.dp).verticalScroll(rememberScrollState()),
                style = Theme[typography][bodySmall], color = Theme[colors][textSecondary])
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(stringResource(Res.string.spoken4_ahead_cancel), { decision.answer(false) }, variant = ButtonVariant.Secondary)
                Button(stringResource(Res.string.spoken4_ahead_send), { decision.answer(true) })
            }
        }
    }
}

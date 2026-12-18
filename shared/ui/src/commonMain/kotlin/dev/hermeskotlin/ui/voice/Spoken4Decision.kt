package dev.hermeskotlin.ui.voice

import com.composeunstyled.UnstyledIcon
import com.composables.icons.lucide.X
import com.composables.icons.lucide.Send
import com.composables.icons.lucide.Mic
import com.composables.icons.lucide.Lucide
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.border
import androidx.compose.foundation.background
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.unit.sp
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.Alignment
import androidx.compose.runtime.remember
import dev.hermeskotlin.core.voice.GoAheadCheck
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

/**
 * The go-ahead before a spoken request with effects reaches Hermes, as a decision that holds the call: sheet glass lifted
 * over the dimmed voice screen, the question in a heading, the request as said with its action picked out (and named
 * above it), how to answer by voice and that silence sends nothing, then two equal answers, the safe one first.
 * [listening] shows that a spoken yes or no is being heard for; [compact] (the cover screen) keeps it to the essentials.
 */
@Composable
internal fun Spoken4DecisionCard(decision: Spoken4Decision?, listening: Boolean = false, compact: Boolean = false) {
    decision ?: return
    val effect = remember(decision.request) { runCatching { GoAheadCheck.effect(decision.request) }.getOrNull() }
    Surface(Modifier.fillMaxWidth(), elevated = true) {
        Column(
            Modifier.padding(if (compact) 10.dp else 16.dp),
            verticalArrangement = Arrangement.spacedBy(if (compact) 6.dp else 10.dp),
        ) {
            Text(
                stringResource(Res.string.spoken4_ahead_card),
                style = Theme[typography][heading].copy(fontSize = if (compact) 15.sp else 17.sp, lineHeight = if (compact) 19.sp else 22.sp),
                color = Theme[colors][text],
            )
            Spoken4Said(decision.request, effect, if (compact) 56.dp else 112.dp, compact)
            Spoken4VoiceHint(listening, compact)
            if (!compact) {
                Text(
                    stringResource(Res.string.port4_polish5_ahead_timeout, (SPOKEN4_CONFIRM_MS / 1000).toInt()),
                    style = Theme[typography][bodySmall],
                    color = Theme[colors][textSecondary],
                )
            }
            DecisionButtons(
                safe = stringResource(Res.string.spoken4_ahead_cancel),
                onSafe = { decision.answer(false) },
                confirm = stringResource(Res.string.spoken4_ahead_send),
                onConfirm = { decision.answer(true) },
                modifier = Modifier.padding(top = if (compact) 0.dp else 4.dp),
                safeIcon = Lucide.X,
                confirmIcon = Lucide.Send,
            )
        }
    }
}

/** The request as it was said, quoted on a well, its action verb picked out where it says it. */
@Composable
private fun Spoken4Said(request: String, effect: String?, maxHeight: Dp, compact: Boolean = false) {
    val verbInk = Theme[colors][text]
    val said = remember(request, effect, verbInk) {
        buildAnnotatedString {
            append(request)
            val at = effect?.let { request.indexOf(it, ignoreCase = true) } ?: -1
            if (effect != null && at >= 0) addStyle(SpanStyle(color = verbInk, fontWeight = FontWeight.SemiBold), at, at + effect.length)
        }
    }
    val shape = RoundedCornerShape(Theme[radii][radiusMedium])
    Row(
        Modifier
            .fillMaxWidth()
            .background(Theme[colors][well], shape)
            .border(1.dp, Theme[colors][stroke], shape)
            .height(IntrinsicSize.Min),
    ) {
        Box(Modifier.padding(vertical = 8.dp).width(3.dp).fillMaxHeight().background(Theme[colors][accent], RoundedCornerShape(2.dp)))
        Text(
            said,
            modifier = Modifier.weight(1f).heightIn(max = maxHeight).verticalScroll(rememberScrollState())
                .padding(horizontal = if (compact) 10.dp else 12.dp, vertical = if (compact) 7.dp else 9.dp),
            style = Theme[typography][if (compact) bodySmall else body],
            color = Theme[colors][text],
        )
    }
}

/** That a spoken yes or no answers too, and whether the microphone is taking it now. */
@Composable
private fun Spoken4VoiceHint(listening: Boolean, compact: Boolean = false) {
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
        // Lit while the microphone takes the answer, quiet otherwise.
        Box(
            Modifier.size(if (compact) 20.dp else 26.dp).background(if (listening) Theme[colors][accentSoft] else Theme[colors][surface2], CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            UnstyledIcon(Lucide.Mic, contentDescription = null, tint = Theme[colors][if (listening) accentText else textSecondary], modifier = Modifier.size(14.dp))
        }
        Text(
            stringResource(if (listening) Res.string.port4_polish5_ahead_listening else Res.string.port4_polish5_ahead_voice),
            style = Theme[typography][bodySmall],
            color = Theme[colors][text],
            modifier = Modifier.weight(1f),
        )
    }
}

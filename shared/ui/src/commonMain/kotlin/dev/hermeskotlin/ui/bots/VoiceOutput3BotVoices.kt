package dev.hermeskotlin.ui.bots

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.composeunstyled.theme.Theme
import dev.hermeskotlin.designsystem.colors
import dev.hermeskotlin.designsystem.stroke
import dev.hermeskotlin.ui.voice.BotPhoneVoicePicker
import dev.hermeskotlin.ui.voice.GatewayVoicePicker

/**
 * The bot editor's voices, so each bot sounds different (round 3): the voice Hermes speaks its replies in, picked from
 * the provider's list with a sample ("Hi, I'm [label]") and saved into the bot's own config at once; and, on a phone,
 * the phone voice that reads its replies when the phone reads them. Called from BotEditor with one line, on its card.
 */
@Composable
internal fun VoiceOutput3BotVoiceRows(profile: String, label: String) {
    val hairline: @Composable () -> Unit = { Box(Modifier.fillMaxWidth().height(1.dp).background(Theme[colors][stroke])) }
    GatewayVoicePicker(profile = profile, botName = label, divider = hairline)
    BotPhoneVoicePicker(profile = profile, divider = hairline)
}

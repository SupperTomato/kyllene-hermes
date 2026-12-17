package dev.hermeskotlin.ui.settings

import androidx.compose.runtime.Composable
import dev.hermeskotlin.core.settings.AppSettings
import dev.hermeskotlin.ui.isDesktop
import dev.hermeskotlin.ui.resources.*
import org.jetbrains.compose.resources.stringResource

/**
 * Settings › Voice: how the app listens. Live words and the pause that follows them, cutting in on this phone, replies
 * to dictated messages read aloud, typing ending a voice chat, voice commands while dictating, and the voice chat on
 * the phone's own recognizer. Starts with a divider, after the rows above it.
 */
@Composable
internal fun VoiceListeningSettings(settings: AppSettings, onUpdate: ((AppSettings) -> AppSettings) -> Unit) {
    Divider()
    SwitchRow(
        title = stringResource(Res.string.listen_live_words),
        detail = stringResource(Res.string.listen_live_words_detail),
        checked = settings.listenLiveWords,
        onCheckedChange = { on -> onUpdate { it.copy(listenLiveWords = on) } },
    )
    if (settings.listenLiveWords) {
        Divider()
        SwitchRow(
            title = stringResource(Res.string.listen_smart_pause),
            detail = stringResource(Res.string.listen_smart_pause_detail),
            checked = settings.listenSmartPause,
            onCheckedChange = { on -> onUpdate { it.copy(listenSmartPause = on) } },
        )
    }
    // Only a phone listens over a reply for someone cutting in.
    if (!isDesktop) {
        Divider()
        SwitchRow(
            title = stringResource(Res.string.listen_cut_in),
            detail = stringResource(if (settings.listenNoiseLine > 0f) Res.string.listen_cut_in_detail_line else Res.string.listen_cut_in_detail),
            checked = settings.listenCutIn,
            onCheckedChange = { on -> onUpdate { it.copy(listenCutIn = on) } },
        )
    }
    Divider()
    SwitchRow(
        title = stringResource(Res.string.listen_read_spoken),
        detail = stringResource(Res.string.listen_read_spoken_detail),
        checked = settings.listenReadSpokenReplies,
        onCheckedChange = { on -> onUpdate { it.copy(listenReadSpokenReplies = on) } },
    )
    Divider()
    SwitchRow(
        title = stringResource(Res.string.listen_typing_ends),
        detail = stringResource(Res.string.listen_typing_ends_detail),
        checked = settings.listenTypingEndsCall,
        onCheckedChange = { on -> onUpdate { it.copy(listenTypingEndsCall = on) } },
    )
    if (settings.dictation) {
        Divider()
        SwitchRow(
            title = stringResource(Res.string.listen_commands),
            detail = stringResource(Res.string.listen_commands_detail),
            checked = settings.listenDictationCommands,
            onCheckedChange = { on -> onUpdate { it.copy(listenDictationCommands = on) } },
        )
    }
    if (!isDesktop) {
        Divider()
        SwitchRow(
            title = stringResource(Res.string.listen_on_device),
            detail = stringResource(Res.string.listen_on_device_detail),
            checked = settings.listenVoiceChatOnDevice,
            onCheckedChange = { on -> onUpdate { it.copy(listenVoiceChatOnDevice = on) } },
        )
    }
}

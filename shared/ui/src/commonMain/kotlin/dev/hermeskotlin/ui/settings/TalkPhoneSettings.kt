package dev.hermeskotlin.ui.settings

import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.runtime.Composable
import dev.hermeskotlin.core.settings.AppSettings
import dev.hermeskotlin.ui.isDesktop
import dev.hermeskotlin.ui.resources.Res
import dev.hermeskotlin.ui.resources.port4_talk4_headset_out_of_view
import dev.hermeskotlin.ui.resources.port4_talk4_headset_out_of_view_detail
import dev.hermeskotlin.ui.resources.port4_talk4_own_reply
import dev.hermeskotlin.ui.resources.port4_talk4_own_reply_detail
import org.jetbrains.compose.resources.stringResource

/**
 * Settings › Voice › Voice chat, Talk on the phone (round 4): Talk reads only its own reply, and the earphones' button
 * starting Talk out of view. Both off until turned on; phone only. Called from the Voice chat page with one line.
 */
@Composable
internal fun ColumnScope.TalkPhoneSettingsRows(settings: AppSettings, onUpdate: ((AppSettings) -> AppSettings) -> Unit) {
    if (!isDesktop) TalkPhoneSettingsRowsBody(settings, onUpdate)
}

/** The rows themselves, wherever they're drawn (a snapshot on the desktop's test JVM too). */
@Composable
internal fun ColumnScope.TalkPhoneSettingsRowsBody(settings: AppSettings, onUpdate: ((AppSettings) -> AppSettings) -> Unit) {
    Divider()
    SwitchRow(
        title = stringResource(Res.string.port4_talk4_own_reply),
        detail = stringResource(Res.string.port4_talk4_own_reply_detail),
        checked = settings.talkOwnReplyOnly,
        onCheckedChange = { on -> onUpdate { it.copy(talkOwnReplyOnly = on) } },
    )
    Divider()
    SwitchRow(
        title = stringResource(Res.string.port4_talk4_headset_out_of_view),
        detail = stringResource(Res.string.port4_talk4_headset_out_of_view_detail),
        checked = settings.talkHeadsetOutOfView,
        onCheckedChange = { on -> onUpdate { it.copy(talkHeadsetOutOfView = on) } },
    )
}

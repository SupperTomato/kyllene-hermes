package dev.hermeskotlin.ui.settings

import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.runtime.Composable
import dev.hermeskotlin.core.settings.*
import dev.hermeskotlin.ui.isDesktop
import dev.hermeskotlin.ui.resources.Res
import dev.hermeskotlin.ui.resources.port4_talkwatch4_by_earphones
import dev.hermeskotlin.ui.resources.port4_talkwatch4_by_earphones_detail
import dev.hermeskotlin.ui.resources.port4_talkwatch4_watch_wake
import dev.hermeskotlin.ui.resources.port4_talkwatch4_watch_wake_detail
import org.jetbrains.compose.resources.stringResource

/**
 * Settings › Voice › Voice chat, Talk on the watch (round 4, talkwatch4): Read replies where your earphones are, and
 * Wake phrase on the watch. Off
 * until turned on; phone only (the desktop has no watch). Called from the Voice chat page with one line.
 */
@Composable
internal fun ColumnScope.TalkWatch4SettingsRows(settings: AppSettings, onUpdate: ((AppSettings) -> AppSettings) -> Unit) {
    if (!isDesktop) TalkWatch4SettingsRowsBody(settings, onUpdate)
}

/** The rows themselves, wherever they're drawn (a snapshot on the desktop's test JVM too). */
@Composable
internal fun ColumnScope.TalkWatch4SettingsRowsBody(settings: AppSettings, onUpdate: ((AppSettings) -> AppSettings) -> Unit) {
    Divider()
    SwitchRow(
        title = stringResource(Res.string.port4_talkwatch4_by_earphones),
        detail = stringResource(Res.string.port4_talkwatch4_by_earphones_detail),
        checked = settings.readRepliesByEarphones,
        onCheckedChange = { on -> onUpdate { it.copy(readRepliesByEarphones = on) } },
    )
    Divider()
    SwitchRow(
        title = stringResource(Res.string.port4_talkwatch4_watch_wake),
        detail = stringResource(Res.string.port4_talkwatch4_watch_wake_detail),
        checked = settings.watchWakePhrase,
        onCheckedChange = { on -> onUpdate { it.copy(watchWakePhrase = on) } },
    )
}

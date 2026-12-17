package dev.hermeskotlin.ui.settings

import android.content.Context
import android.content.pm.PackageManager
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.composeunstyled.Text
import com.composeunstyled.theme.Theme
import dev.hermeskotlin.core.settings.AppSettings
import dev.hermeskotlin.designsystem.*
import dev.hermeskotlin.designsystem.components.*
import dev.hermeskotlin.ui.resources.*
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import org.jetbrains.compose.resources.stringResource

/**
 * Notifications read aloud, kept private (R3-13-14): codes, sign-ins and banking never read, the user's own words and
 * apps on top, and reading only who a notification is from. Under the notification rows, while those are on.
 */
@Composable
internal fun ColumnScope.NoticePrivacyRows(settings: AppSettings, onUpdate: ((AppSettings) -> AppSettings) -> Unit) {
    if (!settings.readNotificationsAloud) return
    val phone = settings.voiceOutput3Phone
    Divider()
    SwitchRow(
        title = stringResource(Res.string.vo3_notice_private_title),
        detail = stringResource(Res.string.vo3_notice_private_detail),
        checked = phone.noticePrivacy,
        onCheckedChange = { on -> onUpdate { s -> s.withVoiceOutput3Phone { it.copy(noticePrivacy = on) } } },
    )
    if (phone.noticePrivacy) {
        Divider()
        NoticeWordsField(phone.noticePrivateWords) { words -> onUpdate { s -> s.withVoiceOutput3Phone { it.copy(noticePrivateWords = words) } } }
        val context = LocalContext.current
        val chosen = settings.readNotificationsApps
        if (chosen.isNotEmpty()) {
            Divider()
            Text(
                stringResource(Res.string.vo3_notice_private_apps),
                style = Theme[typography][bodySmall],
                color = Theme[colors][textTertiary],
                modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
            )
            val labels = remember(chosen) { chosen.associateWith { appLabel(context, it) } }
            chosen.sortedBy { labels[it]?.lowercase() }.forEach { app ->
                SwitchRow(
                    title = labels[app] ?: app,
                    detail = null,
                    checked = app in phone.noticePrivateApps,
                    onCheckedChange = { on ->
                        onUpdate { s -> s.withVoiceOutput3Phone { p -> p.copy(noticePrivateApps = if (on) (p.noticePrivateApps + app).distinct() else p.noticePrivateApps - app) } }
                    },
                )
            }
        }
    }
    Divider()
    SwitchRow(
        title = stringResource(Res.string.vo3_notice_sender_title),
        detail = stringResource(Res.string.vo3_notice_sender_detail),
        checked = phone.noticeSenderOnly,
        onCheckedChange = { on -> onUpdate { s -> s.withVoiceOutput3Phone { it.copy(noticeSenderOnly = on) } } },
    )
}

/** The user's own words, comma-separated, saved a moment after typing stops. */
@OptIn(FlowPreview::class)
@Composable
private fun NoticeWordsField(saved: List<String>, onSave: (List<String>) -> Unit) {
    val title = stringResource(Res.string.vo3_notice_private_words)
    if (!settingShown(title)) return
    val state = rememberTextFieldState(saved.joinToString(", "))
    val current by rememberUpdatedState(saved)
    val save by rememberUpdatedState(onSave)
    LaunchedEffect(state) {
        snapshotFlow { state.text.toString() }.distinctUntilChanged().debounce(600).collect { typed ->
            val words = noticeWords(typed)
            if (words != current) save(words)
        }
    }
    Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(title, style = Theme[typography][body], color = Theme[colors][text])
        TextField(state, Modifier.fillMaxWidth(), placeholder = stringResource(Res.string.vo3_notice_private_words_hint))
    }
}

/** "PIN, salary , " → ["PIN", "salary"]. */
internal fun noticeWords(typed: String): List<String> = typed.split(',', '\n', '，').map { it.trim() }.filter { it.isNotEmpty() }.distinct()

private fun appLabel(context: Context, app: String): String = runCatching {
    val pm = context.packageManager
    pm.getApplicationLabel(pm.getApplicationInfo(app, PackageManager.GET_META_DATA)).toString()
}.getOrDefault(app)

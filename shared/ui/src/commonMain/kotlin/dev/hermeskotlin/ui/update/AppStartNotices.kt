package dev.hermeskotlin.ui.update

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.unit.dp
import com.composeunstyled.Text
import com.composeunstyled.theme.Theme
import dev.hermeskotlin.core.crash.CrashRecord
import dev.hermeskotlin.core.crash.CrashReports
import dev.hermeskotlin.core.crash.CrashSender
import dev.hermeskotlin.core.crash.crashCollectorEndpoint
import dev.hermeskotlin.core.crash.reportText
import dev.hermeskotlin.core.diagnostics.DiagnosticsLog
import dev.hermeskotlin.core.sync.SettingsSync
import dev.hermeskotlin.core.update.WhatsNew
import dev.hermeskotlin.core.update.WhatsNewNotes
import dev.hermeskotlin.designsystem.*
import dev.hermeskotlin.designsystem.components.*
import dev.hermeskotlin.ui.LocalAppSettings
import dev.hermeskotlin.ui.resources.*
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.stringResource
import org.koin.mp.KoinPlatform

/**
 * What the app has to say once as it starts, over whatever screen is open: the last crash (if the app ended in one),
 * then what's new since the version last opened (after an update). Also wakes settings sync, which follows its
 * setting from then on. Each part is skipped where the app's graph doesn't have it (tests, previews).
 */
@Composable
internal fun AppStartNotices(appVersion: String?, releasesRepo: String?) {
    val koin = remember { KoinPlatform.getKoinOrNull() }
    val crashes = remember(koin) { runCatching { koin?.getOrNull<CrashReports>() }.getOrNull() }
    LaunchedEffect(koin) { runCatching { koin?.getOrNull<SettingsSync>() } }
    val crash = crashes?.pending?.collectAsState()?.value
    if (crashes != null && crash != null) {
        CrashReportDialog(crash, onDismiss = crashes::dismiss)
        return
    }
    WhatsNewNotice(appVersion, releasesRepo)
}

/** The last crash: when and what, its redacted trace on demand, Copy, and Send to the user's own collector if set. */
@Composable
internal fun CrashReportDialog(crash: CrashRecord, onDismiss: () -> Unit) {
    val settings = LocalAppSettings.current
    val clipboard = LocalClipboard.current
    val scope = rememberCoroutineScope()
    var details by remember(crash) { mutableStateOf(false) }
    var copied by remember(crash) { mutableStateOf(false) }
    // null: not sent; true / false once it was tried.
    var sent by remember(crash) { mutableStateOf<Boolean?>(null) }
    var sending by remember(crash) { mutableStateOf(false) }
    val collector = crashCollectorEndpoint(settings.crashCollector)
    val sender = remember { runCatching { KoinPlatform.getKoinOrNull()?.getOrNull<CrashSender>() }.getOrNull() }
    LaunchedEffect(crash) {
        // Into the diagnostics log as well, so a bug report made later says the last run crashed.
        KoinPlatform.getKoinOrNull()?.getOrNull<DiagnosticsLog>()?.record("crash", "Last run ended: ${crash.kind} ${crash.type}")
    }
    val report = remember(crash) { crash.reportText() }
    Dialog(
        visible = true,
        onDismissRequest = onDismiss,
        title = stringResource(Res.string.appdesk_crash_title),
        message = stringResource(Res.string.appdesk_crash_message, DiagnosticsLog.formatTime(crash.atMillis), crash.type.substringAfterLast('.').ifBlank { crash.kind }),
        actions = {
            Button(stringResource(Res.string.appdesk_crash_dismiss), onClick = onDismiss, variant = ButtonVariant.Ghost, size = ButtonSize.Small)
            Button(
                stringResource(if (copied) Res.string.appdesk_crash_copied else Res.string.appdesk_crash_copy),
                onClick = { scope.launch { clipboard.setClipEntry(plainTextClipEntry(report)); copied = true } },
                variant = ButtonVariant.Secondary, size = ButtonSize.Small,
            )
            if (collector != null && sender != null) {
                Button(
                    when {
                        sending -> stringResource(Res.string.appdesk_crash_sending)
                        sent == true -> stringResource(Res.string.appdesk_crash_sent)
                        else -> stringResource(Res.string.appdesk_crash_send)
                    },
                    onClick = {
                        if (!sending && sent != true) {
                            sending = true
                            scope.launch {
                                sent = sender.send(collector, crash)
                                sending = false
                            }
                        }
                    },
                    loading = sending, size = ButtonSize.Small,
                )
            }
        },
    ) {
        Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (collector != null && sender != null) {
                Text(stringResource(Res.string.appdesk_crash_send_note), style = Theme[typography][caption], color = Theme[colors][textSecondary])
            }
            if (sent == false) Text(stringResource(Res.string.appdesk_crash_send_failed), style = Theme[typography][caption], color = Theme[colors][danger])
            Button(
                stringResource(if (details) Res.string.appdesk_crash_hide_details else Res.string.appdesk_crash_details),
                onClick = { details = !details }, variant = ButtonVariant.Ghost, size = ButtonSize.Small,
            )
            if (details) {
                SelectionContainer {
                    Text(
                        report,
                        modifier = Modifier.fillMaxWidth().heightIn(max = 280.dp).verticalScroll(rememberScrollState()),
                        style = Theme[typography][code],
                        color = Theme[colors][textSecondary],
                    )
                }
            }
        }
    }
}

/** Once after an update: the notes of the releases since the version last opened, while the setting is on. */
@Composable
private fun WhatsNewNotice(appVersion: String?, releasesRepo: String?) {
    val settings = LocalAppSettings.current
    val whatsNew = remember { runCatching { KoinPlatform.getKoinOrNull()?.getOrNull<WhatsNew>() }.getOrNull() } ?: return
    val scope = rememberCoroutineScope()
    var notes by remember { mutableStateOf<WhatsNewNotes?>(null) }
    // Asking GitHub is what checking for updates allows; off, the version is only noted.
    val allowed = settings.whatsNew && settings.checkForUpdates
    LaunchedEffect(appVersion, releasesRepo, allowed) {
        notes = whatsNew.notesFor(releasesRepo.takeIf { allowed }, appVersion)
    }
    val shown = notes ?: return
    WhatsNewDialog(shown) {
        notes = null
        scope.launch { whatsNew.markSeen(shown.current) }
    }
}

@Composable
internal fun WhatsNewDialog(notes: WhatsNewNotes, onClose: () -> Unit) {
    Dialog(
        visible = true,
        onDismissRequest = onClose,
        title = stringResource(Res.string.appdesk_whats_new_title, notes.current),
        actions = { Button(stringResource(Res.string.appdesk_whats_new_close), onClick = onClose, size = ButtonSize.Small) },
    ) {
        Column(
            Modifier.fillMaxWidth().heightIn(max = 420.dp).verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            for (note in notes.notes) {
                Text(note.title, style = Theme[typography][label], color = Theme[colors][text])
                if (note.body.isNotBlank()) MarkdownText(note.body)
            }
        }
    }
}

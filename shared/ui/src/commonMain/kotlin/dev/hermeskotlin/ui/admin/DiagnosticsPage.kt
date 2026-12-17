package dev.hermeskotlin.ui.admin

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalClipboard
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.composables.icons.lucide.Copy
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.Trash2
import dev.hermeskotlin.core.diagnostics.DiagnosticsLog
import dev.hermeskotlin.designsystem.components.Button
import dev.hermeskotlin.designsystem.components.ButtonSize
import dev.hermeskotlin.designsystem.components.ButtonVariant
import dev.hermeskotlin.designsystem.components.plainTextClipEntry
import dev.hermeskotlin.ui.LocalAppVersion
import dev.hermeskotlin.ui.PlatformBackHandler
import dev.hermeskotlin.ui.chat.rememberMediaActions
import dev.hermeskotlin.ui.isDesktop
import dev.hermeskotlin.ui.resources.*
import dev.hermeskotlin.ui.settings.Section
import dev.hermeskotlin.ui.shareIcon
import dev.hermeskotlin.ui.shareLabel
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.stringResource
import org.koin.compose.koinInject

/**
 * Settings › Diagnostics log: what the app recorded lately (connection changes, gateway-admin errors), kept in
 * memory only. Copy and Share send it redacted, ready for a bug report.
 */
@Composable
internal fun DiagnosticsPage(onBack: () -> Unit, log: DiagnosticsLog = koinInject()) {
    PlatformBackHandler(enabled = true, onBack = onBack)
    val events by log.events.collectAsStateWithLifecycle()
    val clipboard = LocalClipboard.current
    val media = rememberMediaActions()
    val scope = rememberCoroutineScope()
    val confirm = rememberAdminConfirm()
    var copied by remember { mutableStateOf(false) }
    val header = "Kyllene ${LocalAppVersion.current ?: "?"} (${if (isDesktop) "desktop" else "android"})"
    AdminScaffold(stringResource(Res.string.gwadmin_diagnostics), onBack, subtitle = stringResource(Res.string.gwadmin_diagnostics_count, events.size)) {
        AdminHint(stringResource(Res.string.gwadmin_diagnostics_intro))
        if (copied) AdminNoticeLine(AdminNotice(res = Res.string.gwadmin_diagnostics_copied))
        AdminButtons {
            Button(stringResource(Res.string.gwadmin_diagnostics_copy), size = ButtonSize.Small, variant = ButtonVariant.Secondary, leadingIcon = Lucide.Copy, onClick = {
                scope.launch {
                    clipboard.setClipEntry(plainTextClipEntry(log.exportText(header)))
                    copied = true
                }
            })
            Button(shareLabel, size = ButtonSize.Small, variant = ButtonVariant.Secondary, leadingIcon = shareIcon, onClick = {
                val bytes = log.exportText(header).encodeToByteArray()
                if (isDesktop) scope.launch { media.saveOutcome(bytes, FILE_NAME) } else media.share(bytes, FILE_NAME)
            })
            val clear = stringResource(Res.string.gwadmin_diagnostics_clear)
            val ask = AdminAsk(clear, stringResource(Res.string.gwadmin_diagnostics_clear_detail), clear, destructive = true) {
                log.clear()
                copied = false
            }
            Button(clear, size = ButtonSize.Small, variant = ButtonVariant.Ghost, leadingIcon = Lucide.Trash2, onClick = { confirm.ask(ask) }, enabled = events.isNotEmpty())
        }
        Section(stringResource(Res.string.gwadmin_diagnostics_events)) {
            if (events.isEmpty()) AdminHint(stringResource(Res.string.gwadmin_diagnostics_empty))
            // Already redacted when recorded; newest last, as a log reads.
            AdminOutput(events.takeLast(300).map { "${DiagnosticsLog.formatTime(it.timeMillis)}  ${it.category}  ${it.message}" })
        }
    }
    AdminConfirmDialog(confirm)
}

private const val FILE_NAME = "kyllene-diagnostics.txt"

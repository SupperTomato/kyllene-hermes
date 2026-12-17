package dev.hermeskotlin.ui.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog as WindowDialog
import com.composables.icons.lucide.ArrowLeft
import com.composables.icons.lucide.Download
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.ShieldCheck
import com.composables.icons.lucide.Trash2
import com.composeunstyled.Text
import com.composeunstyled.theme.Theme
import dev.hermeskotlin.core.chat.ApprovalChoice
import dev.hermeskotlin.core.chat.ApprovalDecision
import dev.hermeskotlin.core.chat.ApprovalDecisionLog
import dev.hermeskotlin.designsystem.*
import dev.hermeskotlin.designsystem.components.*
import dev.hermeskotlin.ui.chat.rememberMediaActions
import dev.hermeskotlin.ui.components.messageTime
import dev.hermeskotlin.ui.components.uses24HourClock
import dev.hermeskotlin.ui.fullScreenDialogProperties
import dev.hermeskotlin.ui.isDesktop
import dev.hermeskotlin.ui.resources.*
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.pluralStringResource
import org.jetbrains.compose.resources.stringResource
import org.koin.mp.KoinPlatform

/**
 * Settings › Approval history: every approval answered on this device, newest first, to read back and export. Reads
 * the log straight from Koin, so a Settings drawn without it (a test, a preview) leaves the row out.
 */
@Composable
internal fun ApprovalHistoryRow() {
    val log = remember { runCatching { KoinPlatform.getKoinOrNull()?.getOrNull<ApprovalDecisionLog>() }.getOrNull() } ?: return
    val entries by log.entries.collectAsState()
    LaunchedEffect(log) { log.load() }
    var open by remember { mutableStateOf(false) }
    val title = stringResource(Res.string.port2_approval_history)
    val detail = if (entries.isEmpty()) stringResource(Res.string.port2_approval_history_detail_empty)
    else pluralStringResource(Res.plurals.port2_approval_history_detail, entries.size, entries.size)
    if (!settingShown(title, detail)) return
    Divider()
    NavRow(title, detail, Lucide.ShieldCheck, onClick = { open = true })
    if (open) ApprovalHistoryPage(log, entries, onDismiss = { open = false })
}

@Composable
private fun ApprovalHistoryPage(log: ApprovalDecisionLog, entries: List<ApprovalDecision>, onDismiss: () -> Unit) {
    val media = rememberMediaActions()
    val scope = rememberCoroutineScope()
    var confirmClear by remember { mutableStateOf(false) }
    WindowDialog(onDismissRequest = onDismiss, properties = fullScreenDialogProperties()) {
        Column(Modifier.fillMaxSize().background(Theme[colors][background]).windowInsetsPadding(WindowInsets.safeDrawing)) {
            Row(
                Modifier.fillMaxWidth().padding(start = 4.dp, end = 8.dp, top = 6.dp, bottom = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                IconButton(Lucide.ArrowLeft, stringResource(Res.string.common_back), onDismiss)
                Text(
                    stringResource(Res.string.port2_approval_history),
                    Modifier.weight(1f),
                    style = Theme[typography][title],
                    color = Theme[colors][text],
                )
                if (entries.isNotEmpty()) {
                    IconButton(Lucide.Download, stringResource(Res.string.port2_approval_history_export), {
                        val bytes = ApprovalDecisionLog.exportJson(entries).encodeToByteArray()
                        if (isDesktop) scope.launch { media.saveOutcome(bytes, APPROVAL_EXPORT_NAME) } else media.share(bytes, APPROVAL_EXPORT_NAME)
                    })
                    IconButton(Lucide.Trash2, stringResource(Res.string.port2_approval_history_clear), { confirmClear = true })
                }
            }
            if (entries.isEmpty()) {
                Box(Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
                    Text(
                        stringResource(Res.string.port2_approval_history_empty),
                        style = Theme[typography][bodySmall],
                        color = Theme[colors][textSecondary],
                    )
                }
            } else {
                LazyColumn(
                    Modifier.fillMaxSize(),
                    contentPadding = androidx.compose.foundation.layout.PaddingValues(start = 16.dp, end = 16.dp, bottom = 24.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    items(entries, key = { "${it.at}|${it.command.hashCode()}|${it.choice}" }) { ApprovalDecisionCard(it) }
                }
            }
        }
        Dialog(
            visible = confirmClear,
            onDismissRequest = { confirmClear = false },
            title = stringResource(Res.string.port2_approval_history_clear_title),
            message = stringResource(Res.string.port2_approval_history_clear_detail),
            actions = {
                Button(stringResource(Res.string.common_cancel), onClick = { confirmClear = false }, variant = ButtonVariant.Ghost, size = ButtonSize.Small)
                Button(stringResource(Res.string.port2_approval_history_clear), onClick = {
                    confirmClear = false
                    scope.launch { log.clear() }
                }, size = ButtonSize.Small)
            },
        )
    }
}

@Composable
private fun ApprovalDecisionCard(entry: ApprovalDecision) {
    val shape = RoundedCornerShape(Theme[radii][radiusMedium])
    val (label, tint) = decisionLook(entry.decision)
    Column(
        Modifier.fillMaxWidth().background(Theme[colors][surface], shape).border(1.dp, Theme[colors][stroke], shape).padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(
                label,
                style = Theme[typography][caption],
                color = tint,
                modifier = Modifier.background(tint.copy(alpha = 0.12f), RoundedCornerShape(Theme[radii][radiusSmall]))
                    .padding(horizontal = 6.dp, vertical = 2.dp),
            )
            Text(
                listOfNotNull(messageTime(entry.at / 1000.0, uses24HourClock()), entry.chatTitle, entry.gateway).joinToString(" · "),
                Modifier.weight(1f),
                style = Theme[typography][caption],
                color = Theme[colors][textTertiary],
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Text(entry.command, style = Theme[typography][code], color = Theme[colors][text], maxLines = 6, overflow = TextOverflow.Ellipsis)
        val why = listOfNotNull(entry.description.takeIf { it.isNotBlank() }, entry.toolName?.takeIf { it.isNotBlank() }).joinToString(" · ")
        if (why.isNotEmpty()) Text(why, style = Theme[typography][bodySmall], color = Theme[colors][textSecondary])
    }
}

@Composable
private fun decisionLook(choice: ApprovalChoice?): Pair<String, Color> = when (choice) {
    ApprovalChoice.Once -> stringResource(Res.string.port2_approval_once) to Theme[colors][success]
    ApprovalChoice.Session -> stringResource(Res.string.port2_approval_session) to Theme[colors][success]
    ApprovalChoice.Always -> stringResource(Res.string.port2_approval_always) to Theme[colors][warning]
    ApprovalChoice.Deny -> stringResource(Res.string.port2_approval_deny) to Theme[colors][danger]
    null -> "?" to Theme[colors][textTertiary]
}

private const val APPROVAL_EXPORT_NAME = "approval-history.json"

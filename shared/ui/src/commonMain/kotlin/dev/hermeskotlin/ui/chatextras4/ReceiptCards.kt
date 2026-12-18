package dev.hermeskotlin.ui.chatextras4

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.composables.icons.lucide.AlarmClock
import com.composables.icons.lucide.Brain
import com.composables.icons.lucide.ChevronRight
import com.composables.icons.lucide.ListChecks
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.SquareKanban
import com.composables.icons.lucide.UserRound
import com.composeunstyled.Text
import com.composeunstyled.UnstyledIcon
import com.composeunstyled.theme.Theme
import dev.hermeskotlin.core.chat.ToolActivity
import dev.hermeskotlin.core.chat.ToolReceipt
import dev.hermeskotlin.designsystem.accentText
import dev.hermeskotlin.designsystem.bodySmall
import dev.hermeskotlin.designsystem.caption
import dev.hermeskotlin.designsystem.colors
import dev.hermeskotlin.designsystem.components.glass
import dev.hermeskotlin.designsystem.textSecondary
import dev.hermeskotlin.designsystem.textTertiary
import dev.hermeskotlin.designsystem.typography
import dev.hermeskotlin.designsystem.warning
import dev.hermeskotlin.ui.LocalShortcuts
import dev.hermeskotlin.ui.Shortcut
import dev.hermeskotlin.ui.SidebarPage
import dev.hermeskotlin.ui.resources.*
import org.jetbrains.compose.resources.pluralStringResource
import org.jetbrains.compose.resources.stringResource

/**
 * A run of one call with a receipt shows as its card; anything else as [fallback] (the plain tool line). The receipt
 * was parsed when the call finished (core ToolReceipts.kt), so nothing is parsed while the chat draws.
 */
@Composable
fun ChatExtras4ReceiptOr(run: List<ToolActivity>, fallback: @Composable () -> Unit) {
    val tool = run.singleOrNull()
    val receipt = tool?.receipt?.takeIf { !tool.running }
    when {
        receipt == null -> fallback()
        receipt is ToolReceipt.ForMe -> ForMeReceipt(tool.id, receipt)
        else -> ReceiptCard(receipt)
    }
}

@Composable
internal fun ReceiptCard(receipt: ToolReceipt) {
    val shortcuts = LocalShortcuts.current
    when (receipt) {
        is ToolReceipt.Job -> ReceiptCardView(
            icon = Lucide.AlarmClock,
            title = stringResource(jobTitle(receipt.action), receipt.name),
            lines = listOfNotNull(
                receipt.schedule,
                receipt.next?.let { stringResource(Res.string.cx4_receipt_next, receiptTime(it)) },
                receipt.delivery.takeIf { it.isNotEmpty() }?.let { stringResource(Res.string.cx4_receipt_delivers, it.joinToString(", ")) },
            ),
            flag = when {
                receipt.offline -> stringResource(Res.string.cx4_receipt_offline)
                receipt.paused && receipt.action != "remove" -> stringResource(Res.string.cx4_receipt_paused)
                else -> null
            },
            // Removed, there's no job to open.
            onOpen = if (receipt.action == "remove") null else ({ shortcuts.fire(Shortcut.Go(SidebarPage.Scheduled)) }),
            openLabel = stringResource(Res.string.cx4_receipt_open_scheduled),
        )
        is ToolReceipt.Task -> ReceiptCardView(
            icon = Lucide.SquareKanban,
            title = stringResource(Res.string.cx4_receipt_task_created, receipt.title),
            lines = listOfNotNull(
                listOfNotNull(receipt.board ?: stringResource(Res.string.cx4_receipt_default_board), receipt.status).joinToString(" · "),
                receipt.assignee?.let { stringResource(Res.string.cx4_receipt_assignee, it) },
                receipt.waitingOn?.let { stringResource(Res.string.cx4_receipt_waiting_on, it) },
            ),
            flag = null,
            onOpen = null,
            openLabel = null,
        )
        is ToolReceipt.ForMe -> ReceiptCardView(
            icon = Lucide.ListChecks,
            title = pluralStringResource(Res.plurals.cx4_forme_asked, receipt.items.size, receipt.items.size),
            lines = receipt.items,
            flag = null,
            onOpen = null,
            openLabel = null,
        )
        is ToolReceipt.Memory -> {
            val counts = listOfNotNull(
                receipt.actions["add"]?.let { pluralStringResource(Res.plurals.cx4_receipt_memory_added, it, it) },
                receipt.actions["patch"]?.let { pluralStringResource(Res.plurals.cx4_receipt_memory_updated, it, it) },
                receipt.actions["remove"]?.let { pluralStringResource(Res.plurals.cx4_receipt_memory_removed, it, it) },
            ).joinToString(", ")
            ReceiptCardView(
                icon = if (receipt.user) Lucide.UserRound else Lucide.Brain,
                title = stringResource(if (receipt.user) Res.string.cx4_receipt_profile else Res.string.cx4_receipt_memory),
                lines = listOfNotNull(counts.takeIf { it.isNotEmpty() }, stringResource(Res.string.cx4_receipt_unchanged).takeIf { receipt.unchanged }),
                flag = stringResource(Res.string.cx4_receipt_pending).takeIf { receipt.pending },
                onOpen = null,
                openLabel = null,
            )
        }
    }
}

private fun jobTitle(action: String) = when (action) {
    "create" -> Res.string.cx4_receipt_job_created
    "pause" -> Res.string.cx4_receipt_job_paused
    "resume" -> Res.string.cx4_receipt_job_resumed
    "remove" -> Res.string.cx4_receipt_job_removed
    else -> Res.string.cx4_receipt_job_updated
}

/** "2026-12-19T07:00:00+00:00" as "2026-12-19 07:00"; anything else as it came. */
internal fun receiptTime(iso: String): String {
    val match = Regex("^(\\d{4}-\\d{2}-\\d{2})[T ](\\d{2}:\\d{2})").find(iso) ?: return iso.take(40)
    return "${match.groupValues[1]} ${match.groupValues[2]}"
}

/** The card: a glass row with the kind's icon, what was done, its details and a flag (paused, pending…). */
@Composable
internal fun ReceiptCardView(
    icon: ImageVector,
    title: String,
    lines: List<String>,
    flag: String?,
    onOpen: (() -> Unit)?,
    openLabel: String?,
) {
    val shape = RoundedCornerShape(16.dp)
    Row(
        Modifier.fillMaxWidth().heightIn(min = 48.dp).glass(shape)
            .then(if (onOpen != null) Modifier.clickable(onClickLabel = openLabel, role = Role.Button, onClick = onOpen) else Modifier)
            .padding(horizontal = 12.dp, vertical = 10.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        UnstyledIcon(icon, contentDescription = null, tint = Theme[colors][accentText], modifier = Modifier.size(18.dp))
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(title, style = Theme[typography][bodySmall], color = Theme[colors][dev.hermeskotlin.designsystem.text], maxLines = 2, overflow = TextOverflow.Ellipsis)
            lines.forEach { line ->
                Text(line, style = Theme[typography][caption], color = Theme[colors][textSecondary], maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
            if (flag != null) Text(flag, style = Theme[typography][caption], color = Theme[colors][warning])
        }
        if (onOpen != null) UnstyledIcon(Lucide.ChevronRight, contentDescription = null, tint = Theme[colors][textTertiary], modifier = Modifier.size(16.dp))
    }
}

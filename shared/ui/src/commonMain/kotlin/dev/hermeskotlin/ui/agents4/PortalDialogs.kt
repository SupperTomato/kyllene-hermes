package dev.hermeskotlin.ui.agents4

import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.draw.clip
import androidx.compose.ui.Alignment
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.border
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.text.KeyboardOptions
import com.composables.icons.lucide.ExternalLink
import com.composables.icons.lucide.Lucide
import com.composeunstyled.Text
import com.composeunstyled.theme.Theme
import dev.hermeskotlin.designsystem.*
import dev.hermeskotlin.designsystem.components.*
import dev.hermeskotlin.ui.resources.*
import dev.hermeskotlin.ui.settings.SwitchRow
import org.jetbrains.compose.resources.stringResource

/**
 * The Nous Portal page's questions. Each money step shows its amount and card before its own button runs it; deleting
 * the account takes two explicit steps, the first listing what is lost.
 */
@Composable
internal fun PortalDialogs(
    ask: PortalAsk?,
    onDismiss: () -> Unit,
    onTopUp: (amount: String, shown: String, card: String?) -> Unit,
    onConfirmTopUp: (amount: String) -> Unit,
    onAutoRefill: (enabled: Boolean, threshold: String, reloadTo: String) -> Unit,
    onConfirmAutoRefill: (enabled: Boolean, threshold: String, reloadTo: String) -> Unit,
    onDeleteContinue: () -> Unit,
    onDeleteOpen: (String) -> Unit,
    onSwitchConfirm: () -> Unit,
    onOpen: (String) -> Unit,
    inPlace: Boolean = false,
) {
    var shown by remember { mutableStateOf(ask) }
    if (ask != null) shown = ask
    val current = shown ?: return
    val cancel: @Composable RowScope.() -> Unit = {
        Button(stringResource(Res.string.common_cancel), onClick = onDismiss, variant = ButtonVariant.Ghost, size = ButtonSize.Small)
    }
    when (current) {
        is PortalAsk.TopUp -> {
            var picked by remember(current) { mutableStateOf(current.presets.firstOrNull()) }
            Ask(
                inPlace, ask != null, onDismiss,
                title = stringResource(Res.string.pt4_top_up_title),
                message = stringResource(Res.string.pt4_top_up_detail),
                actions = {
                    cancel()
                    Button(
                        stringResource(Res.string.pt4_next),
                        onClick = { picked?.let { onTopUp(it.first, it.second, current.card) } },
                        variant = ButtonVariant.Primary,
                        size = ButtonSize.Small,
                        enabled = picked != null,
                    )
                },
            ) {
                Chips { current.presets.forEach { preset -> Chip(preset.second, selected = picked == preset, onClick = { picked = preset }) } }
            }
        }
        is PortalAsk.ConfirmTopUp -> Ask(
            inPlace, ask != null, onDismiss,
            title = stringResource(Res.string.pt4_top_up_confirm_title, current.shown),
            message = null,
            actions = { MoneyButtons(onDismiss, stringResource(Res.string.pt4_top_up_buy, current.shown)) { onConfirmTopUp(current.amount) } },
        ) {
            // What the user gets and where it's charged, each on its own line, before the one sentence about when.
            MoneySummary(
                stringResource(Res.string.pl4_portal_you_get) to stringResource(Res.string.pl4_portal_credits, portalCents(current.amount, current.shown)),
                stringResource(Res.string.pl4_portal_charged_to) to (current.card ?: stringResource(Res.string.pt4_your_card)),
            )
            MoneyNote(stringResource(Res.string.pl4_portal_charged_now))
        }
        is PortalAsk.AutoRefill -> {
            var on by remember(current) { mutableStateOf(current.current?.enabled ?: true) }
            val threshold = rememberTextFieldState(current.current?.thresholdUsd.orEmpty())
            val reloadTo = rememberTextFieldState(current.current?.reloadToUsd.orEmpty())
            val valid = !on || (threshold.text.toString().toDoubleOrNull()?.let { it > 0 } == true && reloadTo.text.toString().toDoubleOrNull()?.let { it > 0 } == true)
            Ask(
                inPlace, ask != null, onDismiss,
                title = stringResource(Res.string.pt4_auto_refill),
                message = stringResource(Res.string.pt4_auto_refill_detail),
                actions = {
                    cancel()
                    Button(
                        stringResource(Res.string.pt4_next),
                        onClick = { onAutoRefill(on, threshold.text.toString().trim(), reloadTo.text.toString().trim()) },
                        variant = ButtonVariant.Primary,
                        size = ButtonSize.Small,
                        enabled = valid,
                    )
                },
            ) {
                SwitchRow(stringResource(Res.string.pt4_auto_refill_switch), null, checked = on, onCheckedChange = { on = it })
                if (on) {
                    TextField(threshold, label = stringResource(Res.string.pt4_auto_refill_below), placeholder = "5", keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal))
                    TextField(reloadTo, label = stringResource(Res.string.pt4_auto_refill_charge), placeholder = "20", keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal))
                }
            }
        }
        is PortalAsk.ConfirmAutoRefill -> Ask(
            inPlace, ask != null, onDismiss,
            title = stringResource(if (current.enabled) Res.string.pt4_auto_refill_confirm_on else Res.string.pt4_auto_refill_confirm_off),
            message = null,
            actions = { MoneyButtons(onDismiss, stringResource(Res.string.pt4_save)) { onConfirmAutoRefill(current.enabled, current.threshold, current.reloadTo) } },
        ) {
            if (current.enabled) {
                MoneySummary(
                    stringResource(Res.string.pl4_portal_refill_below) to portalCents(current.threshold, "$" + current.threshold),
                    stringResource(Res.string.pl4_portal_refill_to) to portalCents(current.reloadTo, "$" + current.reloadTo),
                    stringResource(Res.string.pl4_portal_charged_to) to (current.card ?: stringResource(Res.string.pt4_your_card)),
                )
                MoneyNote(stringResource(Res.string.pl4_portal_refill_note))
            } else {
                MoneyNote(stringResource(Res.string.pt4_auto_refill_confirm_off_detail))
            }
        }
        is PortalAsk.StepUp -> Ask(
            inPlace, ask != null, onDismiss,
            title = stringResource(Res.string.pt4_step_up_title),
            message = stringResource(Res.string.pt4_step_up_detail),
            actions = { cancel() },
        ) {
            val code = current.code
            if (code == null) {
                Spinner()
            } else {
                Text(code.code, style = Theme[typography][dev.hermeskotlin.designsystem.code].copy(fontWeight = FontWeight.SemiBold, fontSize = 22.sp), color = Theme[colors][text])
                Button(stringResource(Res.string.pt4_open_sign_in), onClick = { onOpen(code.url) }, variant = ButtonVariant.Secondary, size = ButtonSize.Small, leadingIcon = Lucide.ExternalLink)
            }
        }
        is PortalAsk.DeleteFirst -> Ask(
            inPlace, ask != null, onDismiss,
            title = stringResource(Res.string.pt4_delete_title),
            message = stringResource(Res.string.pt4_delete_detail),
            actions = {
                cancel()
                Button(stringResource(Res.string.pt4_delete_continue), onClick = onDeleteContinue, variant = ButtonVariant.Danger, size = ButtonSize.Small)
            },
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Lost(stringResource(Res.string.pt4_delete_lost_plan, current.plan ?: "—"))
                Lost(stringResource(Res.string.pt4_delete_lost_balance, current.balance ?: "—"))
                Lost(stringResource(Res.string.pt4_delete_lost_connectors))
                Lost(stringResource(Res.string.pt4_delete_lost_cloud))
                Lost(stringResource(Res.string.pt4_delete_lost_gateway))
            }
        }
        is PortalAsk.DeleteSecond -> Ask(
            inPlace, ask != null, onDismiss,
            title = stringResource(Res.string.pt4_delete_second_title),
            message = stringResource(Res.string.pt4_delete_second_detail),
            actions = {
                cancel()
                Button(stringResource(Res.string.pt4_delete_open), onClick = { onDeleteOpen(current.portalUrl) }, variant = ButtonVariant.Danger, size = ButtonSize.Small, leadingIcon = Lucide.ExternalLink)
            },
        )
        PortalAsk.SwitchAccount -> Ask(
            inPlace, ask != null, onDismiss,
            title = stringResource(Res.string.pt4_switch_title),
            message = stringResource(Res.string.pt4_switch_detail),
            actions = {
                cancel()
                Button(stringResource(Res.string.pt4_switch_account), onClick = onSwitchConfirm, variant = ButtonVariant.Primary, size = ButtonSize.Small)
            },
        )
        is PortalAsk.Message -> Ask(
            inPlace, ask != null, onDismiss,
            title = stringResource(if (current.error) Res.string.pt4_didnt_work else Res.string.pt4_title),
            message = current.words,
            actions = { Button(stringResource(Res.string.ag4_done), onClick = onDismiss, variant = ButtonVariant.Primary, size = ButtonSize.Small) },
        )
    }
}

@Composable
private fun Ask(
    inPlace: Boolean,
    visible: Boolean,
    onDismiss: () -> Unit,
    title: String,
    message: String?,
    actions: @Composable RowScope.() -> Unit,
    content: @Composable ColumnScope.() -> Unit = {},
) {
    if (inPlace) DialogCard(title, message, actions = actions, content = content)
    else Dialog(visible = visible, onDismissRequest = onDismiss, title = title, message = message, actions = actions, content = content)
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Chips(content: @Composable () -> Unit) {
    FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) { content() }
}

/** A money step's facts, one per row: the name quiet on the left, the value plain on the right. */
@Composable
private fun MoneySummary(vararg rows: Pair<String, String>) {
    val shape = RoundedCornerShape(Theme[radii][radiusMedium])
    Column(
        Modifier.fillMaxWidth().clip(shape).background(Theme[colors][surface2], shape).border(1.dp, Theme[colors][stroke], shape)
            .padding(horizontal = 14.dp, vertical = 4.dp),
    ) {
        rows.forEachIndexed { i, (name, value) ->
            if (i > 0) Box(Modifier.fillMaxWidth().height(1.dp).background(Theme[colors][stroke]))
            Row(Modifier.fillMaxWidth().heightIn(min = 44.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(name, style = Theme[typography][bodySmall], color = Theme[colors][textSecondary], modifier = Modifier.weight(1f))
                Text(value, style = Theme[typography][body].copy(fontWeight = FontWeight.SemiBold), color = Theme[colors][text], textAlign = TextAlign.End)
            }
        }
    }
}

/** The sentence under the facts, at reading contrast, with room before the buttons. */
@Composable
private fun MoneyNote(words: String) {
    Text(words, style = Theme[typography][bodySmall], color = Theme[colors][text], modifier = Modifier.padding(bottom = 8.dp))
}

/**
 * Cancel and the paying button, side by side at a full 48dp: Cancel a tonal button, not a bare link, and the paying
 * one the primary without its glow, so neither looks like a lure.
 */
@Composable
private fun RowScope.MoneyButtons(onDismiss: () -> Unit, confirm: String, onConfirm: () -> Unit) {
    CompositionLocalProvider(LocalGlow provides false) {
        Button(stringResource(Res.string.common_cancel), onClick = onDismiss, variant = ButtonVariant.Secondary, modifier = Modifier.heightIn(min = 48.dp))
        Button(confirm, onClick = onConfirm, variant = ButtonVariant.Primary, modifier = Modifier.heightIn(min = 48.dp))
    }
}

/** "25" as "$25.00" when it's a plain amount in dollars; otherwise what the gateway showed. */
internal fun portalCents(amount: String, shown: String): String {
    val value = amount.trim().toDoubleOrNull() ?: return shown
    if (!shown.trim().startsWith("$") || value < 0 || value > 1_000_000) return shown
    val cents = kotlin.math.round(value * 100).toLong()
    return "$" + (cents / 100) + "." + (cents % 100).toString().padStart(2, '0')
}

@Composable
private fun Lost(words: String) {
    // A hanging indent: a wrapped line starts under the words, not under the bullet.
    androidx.compose.foundation.layout.Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        Text("•", style = Theme[typography][bodySmall], color = Theme[colors][textTertiary])
        Text(words, style = Theme[typography][bodySmall], color = Theme[colors][text], modifier = Modifier.weight(1f))
    }
}

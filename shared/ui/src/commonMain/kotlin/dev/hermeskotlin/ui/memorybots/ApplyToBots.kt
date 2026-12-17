package dev.hermeskotlin.ui.memorybots

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.composables.icons.lucide.CircleCheck
import com.composables.icons.lucide.CircleX
import com.composables.icons.lucide.Copy
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.X
import com.composeunstyled.Text
import com.composeunstyled.UnstyledIcon
import com.composeunstyled.theme.Theme
import dev.hermeskotlin.core.bots.Bot
import dev.hermeskotlin.core.bots.BotsApi
import dev.hermeskotlin.core.config.ConfigApi
import dev.hermeskotlin.core.config.ConfigEntry
import dev.hermeskotlin.core.config.configPatch
import dev.hermeskotlin.core.gateway.GatewayUrl
import dev.hermeskotlin.core.memorybots.ApplyOutcome
import dev.hermeskotlin.core.memorybots.applyToBots
import dev.hermeskotlin.designsystem.*
import dev.hermeskotlin.designsystem.components.*
import dev.hermeskotlin.ui.resources.*
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonPrimitive
import org.jetbrains.compose.resources.stringResource
import org.koin.mp.KoinPlatform

/** A per-bot setting just saved on one bot's Config page, offered to the others. */
data class SavedBotSetting(val key: String, val label: String, val value: JsonElement)

/** [entry] saved as [value], as the apply-to-bots bar offers it. */
fun savedBotSetting(entry: ConfigEntry, value: JsonElement) = SavedBotSetting(entry.key, entry.label, value)

private fun JsonElement.shown(): String = (this as? JsonPrimitive)?.content?.ifEmpty { "\"\"" } ?: toString().take(60)

private sealed interface ApplyStep {
    data object Picking : ApplyStep
    data class Confirm(val targets: List<Bot>) : ApplyStep
    data class Running(val done: List<ApplyOutcome>, val total: Int) : ApplyStep
    data class Done(val outcomes: List<ApplyOutcome>) : ApplyStep
}

/**
 * Under a bot's Config page, after a change was saved: "Apply to other bots…". The user picks bots (or all), sees
 * exactly which setting goes to which bots and says yes; the setting is then written to each in turn, and a summary
 * says which took it and which didn't and why. After hermes-alado's apply-all.
 */
@Composable
fun ApplyToBotsBar(gateway: GatewayUrl, profile: String, saved: SavedBotSetting?, onDismiss: () -> Unit, modifier: Modifier = Modifier) {
    val config = remember { runCatching { KoinPlatform.getKoinOrNull()?.getOrNull<ConfigApi>() }.getOrNull() } ?: return
    val bots = remember { runCatching { KoinPlatform.getKoinOrNull()?.getOrNull<BotsApi>() }.getOrNull() } ?: return
    var step by remember { mutableStateOf<ApplyStep?>(null) }
    var roster by remember { mutableStateOf<List<Bot>?>(null) }
    val chosen = remember { mutableStateListOf<String>() }
    val scope = rememberCoroutineScope()
    val setting = saved ?: return
    LaunchedEffect(step is ApplyStep.Picking) {
        if (step is ApplyStep.Picking && roster == null) {
            roster = runCatching { bots.roster().bots.filter { it.name != profile } }.getOrDefault(emptyList())
        }
    }
    Row(
        modifier.fillMaxWidth().padding(10.dp).background(Theme[colors][surfaceElevated], RoundedCornerShape(12.dp)).padding(horizontal = 12.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(stringResource(Res.string.mbots_apply_bar, setting.label), style = Theme[typography][bodySmall], color = Theme[colors][text], modifier = Modifier.weight(1f))
        Button(stringResource(Res.string.mbots_apply_open), onClick = { chosen.clear(); step = ApplyStep.Picking }, size = ButtonSize.Small, leadingIcon = Lucide.Copy)
        IconButton(Lucide.X, contentDescription = stringResource(Res.string.mbots_close), onClick = onDismiss, iconSize = 16.dp)
    }
    val current = step
    BottomSheet(visible = current is ApplyStep.Picking, onDismiss = { step = null }) {
        SheetHeader(stringResource(Res.string.mbots_apply_title, setting.label), stringResource(Res.string.mbots_apply_detail, setting.value.shown()))
        val all = roster
        if (all == null) {
            Box(Modifier.fillMaxWidth().padding(24.dp), contentAlignment = Alignment.Center) { Spinner() }
            return@BottomSheet
        }
        if (all.isEmpty()) {
            Text(stringResource(Res.string.mbots_apply_no_bots), style = Theme[typography][bodySmall], color = Theme[colors][textTertiary], modifier = Modifier.padding(18.dp))
            return@BottomSheet
        }
        Row(Modifier.fillMaxWidth().padding(horizontal = 14.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(stringResource(Res.string.mbots_apply_all), onClick = { chosen.clear(); chosen.addAll(all.map { it.name }) }, size = ButtonSize.Small, variant = ButtonVariant.Secondary)
            Button(stringResource(Res.string.mbots_apply_none), onClick = { chosen.clear() }, size = ButtonSize.Small, variant = ButtonVariant.Ghost)
        }
        LazyColumn(Modifier.fillMaxWidth().heightIn(max = 380.dp)) {
            items(all, key = { it.name }) { bot ->
                val on = bot.name in chosen
                Row(
                    Modifier.fillMaxWidth().toggleable(on, role = Role.Checkbox) { if (it) chosen.add(bot.name) else chosen.remove(bot.name) }.padding(horizontal = 18.dp, vertical = 10.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(bot.label, style = Theme[typography][body], color = Theme[colors][text])
                        Text("@${bot.name}", style = Theme[typography][caption], color = Theme[colors][textTertiary])
                    }
                    Switch(on)
                }
            }
        }
        Row(Modifier.fillMaxWidth().padding(14.dp), horizontalArrangement = Arrangement.End) {
            Button(
                stringResource(Res.string.mbots_apply_go, chosen.size),
                onClick = { step = ApplyStep.Confirm(all.filter { it.name in chosen }) },
                size = ButtonSize.Small,
                enabled = chosen.isNotEmpty(),
            )
        }
    }
    val confirming = current as? ApplyStep.Confirm
    val apply = stringResource(Res.string.mbots_apply_confirm)
    Dialog(
        visible = confirming != null,
        onDismissRequest = { step = ApplyStep.Picking },
        title = stringResource(Res.string.mbots_apply_confirm_title, setting.label),
        message = confirming?.let { stringResource(Res.string.mbots_apply_confirm_detail, setting.key, setting.value.shown(), it.targets.size, it.targets.joinToString(", ") { b -> b.label }) },
        actions = {
            Button(stringResource(Res.string.common_cancel), onClick = { step = ApplyStep.Picking }, variant = ButtonVariant.Ghost, size = ButtonSize.Small)
            Button(apply, onClick = {
                val targets = confirming?.targets.orEmpty().map { it.name }
                step = ApplyStep.Running(emptyList(), targets.size)
                scope.launch {
                    val outcomes = applyToBots(targets, write = { p -> config.save(gateway, p, configPatch(setting.key, setting.value)) }) { one ->
                        val running = step as? ApplyStep.Running
                        if (running != null) step = running.copy(done = running.done + one)
                    }
                    step = ApplyStep.Done(outcomes)
                }
            }, size = ButtonSize.Small)
        },
    )
    val finished = (current as? ApplyStep.Done)?.outcomes ?: (current as? ApplyStep.Running)?.done
    Dialog(
        visible = current is ApplyStep.Running || current is ApplyStep.Done,
        onDismissRequest = { if (current is ApplyStep.Done) { step = null; onDismiss() } },
        title = stringResource(Res.string.mbots_apply_result_title, setting.label),
        message = (current as? ApplyStep.Running)?.let { stringResource(Res.string.mbots_apply_running, it.done.size, it.total) }
            ?: (current as? ApplyStep.Done)?.outcomes?.let { o -> stringResource(Res.string.mbots_apply_result, o.count { it.ok }, o.count { !it.ok }) },
        actions = {
            Button(stringResource(Res.string.mbots_close), onClick = { step = null; onDismiss() }, size = ButtonSize.Small, enabled = current is ApplyStep.Done)
        },
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            finished.orEmpty().forEach { outcome ->
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    UnstyledIcon(
                        if (outcome.ok) Lucide.CircleCheck else Lucide.CircleX,
                        contentDescription = null,
                        tint = Theme[colors][if (outcome.ok) success else danger],
                        modifier = Modifier.size(14.dp),
                    )
                    Text(
                        if (outcome.ok) outcome.profile else "${outcome.profile}: ${outcome.error.orEmpty()}",
                        style = Theme[typography][bodySmall],
                        color = Theme[colors][textSecondary],
                    )
                }
            }
        }
    }
}

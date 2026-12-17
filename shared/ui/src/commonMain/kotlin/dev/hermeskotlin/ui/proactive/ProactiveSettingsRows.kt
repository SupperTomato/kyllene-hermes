package dev.hermeskotlin.ui.proactive

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.unit.dp
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.Sparkles
import dev.hermeskotlin.core.bots.Bot
import dev.hermeskotlin.core.bots.BotsApi
import dev.hermeskotlin.core.chat.ChatState
import dev.hermeskotlin.core.models.ModelsApi
import dev.hermeskotlin.core.proactive.PROACTIVE_RECAP_CHOICES
import dev.hermeskotlin.core.proactive.ProactiveSettings
import dev.hermeskotlin.core.settings.AppSettings
import dev.hermeskotlin.designsystem.components.*
import dev.hermeskotlin.ui.chat.ModelPickerState
import dev.hermeskotlin.ui.chat.ModelSheet
import dev.hermeskotlin.ui.resources.*
import dev.hermeskotlin.ui.settings.Divider
import dev.hermeskotlin.ui.settings.Field
import dev.hermeskotlin.ui.settings.NavRow
import dev.hermeskotlin.ui.settings.SwitchRow
import org.jetbrains.compose.resources.stringResource

/**
 * Settings › Chat: "where we left off" recaps, the summary across bots, the model they're written with, and ticking
 * tasks back into notes. Everything that runs a model by itself is off until switched on, and says how often it runs
 * and that each run is a paid model turn.
 */
@Composable
internal fun ProactiveSettingsRows(settings: AppSettings, onUpdate: ((AppSettings) -> AppSettings) -> Unit) {
    val own = settings.proactive
    fun change(edit: (ProactiveSettings) -> ProactiveSettings) = onUpdate { it.copy(proactive = edit(it.proactive)) }
    Divider()
    val off = stringResource(Res.string.proactive_off)
    val choices = PROACTIVE_RECAP_CHOICES.associateWith { hours ->
        when {
            hours == 0 -> off
            hours < 24 -> stringResource(Res.string.proactive_hours, hours)
            else -> stringResource(Res.string.proactive_days, hours / 24)
        }
    }
    Field(stringResource(Res.string.proactive_settings_recap), stringResource(Res.string.proactive_settings_recap_detail)) {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            for ((hours, name) in choices) Chip(name, selected = own.recapAfterHours == hours, onClick = { change { it.copy(recapAfterHours = hours) } })
        }
    }
    if (own.recapAfterHours > 0) {
        SwitchRow(
            title = stringResource(Res.string.proactive_settings_recap_speak),
            detail = stringResource(Res.string.proactive_settings_recap_speak_detail),
            checked = own.recapSpeak,
            onCheckedChange = { on -> change { it.copy(recapSpeak = on) } },
        )
    }
    Divider()
    SwitchRow(
        title = stringResource(Res.string.proactive_settings_overview),
        detail = stringResource(Res.string.proactive_settings_overview_detail, own.overviewGapMinutes),
        checked = own.overview,
        onCheckedChange = { on -> change { it.copy(overview = on) } },
    )
    if (own.overview) {
        Field(stringResource(Res.string.proactive_settings_overview_gap)) {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                for (minutes in listOf(30, 60, 180, 360)) {
                    val name = if (minutes < 60) stringResource(Res.string.proactive_minutes, minutes) else stringResource(Res.string.proactive_hours, minutes / 60)
                    Chip(name, selected = own.overviewGapMinutes == minutes, onClick = { change { it.copy(overviewGapMinutes = minutes) } })
                }
            }
        }
        OverviewBotsField(own.overviewBots) { bots -> change { it.copy(overviewBots = bots) } }
        SwitchRow(
            title = stringResource(Res.string.proactive_settings_overview_waiting),
            detail = stringResource(Res.string.proactive_settings_overview_waiting_detail),
            checked = own.overviewWaiting,
            onCheckedChange = { on -> change { it.copy(overviewWaiting = on) } },
        )
    }
    SummaryModelRow(settings, onUpdate)
    Divider()
    SwitchRow(
        title = stringResource(Res.string.proactive_settings_tasks),
        detail = stringResource(Res.string.proactive_settings_tasks_detail),
        checked = own.tasksWriteBack,
        onCheckedChange = { on -> change { it.copy(tasksWriteBack = on) } },
    )
    if (!dev.hermeskotlin.ui.isDesktop) SwitchRow(
        title = stringResource(Res.string.proactive_settings_notify),
        detail = stringResource(Res.string.proactive_settings_notify_detail),
        checked = own.notifyCheckIns,
        onCheckedChange = { on -> change { it.copy(notifyCheckIns = on) } },
    )
}

/** Which bots the summary reads: chips from the gateway's roster; none picked reads every bot. Hidden without one. */
@Composable
private fun OverviewBotsField(chosen: List<String>, onChange: (List<String>) -> Unit) {
    val api = remember { proactiveKoin<BotsApi>() } ?: return
    var roster by remember { mutableStateOf<List<Bot>>(emptyList()) }
    LaunchedEffect(Unit) { roster = runCatching { api.roster().bots }.getOrNull().orEmpty() }
    if (roster.size < 2) return
    Field(stringResource(Res.string.proactive_settings_overview_bots), stringResource(Res.string.proactive_settings_overview_bots_detail)) {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Chip(stringResource(Res.string.proactive_all_bots), selected = chosen.isEmpty(), onClick = { onChange(emptyList()) })
            for (bot in roster) {
                val on = bot.name in chosen
                Chip(bot.label, selected = on, onClick = { onChange(if (on) chosen - bot.name else chosen + bot.name) })
            }
        }
    }
}

/**
 * The model summaries are written with: by default the assistant panel's faster model (Settings › Voice) when one is
 * set, else the bot's own; a model picked here wins. Hidden where the app's objects aren't there.
 */
@Composable
private fun SummaryModelRow(settings: AppSettings, onUpdate: ((AppSettings) -> AppSettings) -> Unit) {
    val models = remember { proactiveKoin<ModelsApi>() } ?: return
    val own = settings.proactive
    if (!own.overview && own.recapAfterHours == 0 && !own.ideas) return
    var open by remember { mutableStateOf(false) }
    var picker by remember { mutableStateOf(ModelPickerState()) }
    LaunchedEffect(open) {
        if (!open) return@LaunchedEffect
        picker = picker.copy(loading = true, error = null)
        picker = runCatching { models.options() }.fold({ ModelPickerState(catalog = it) }, { ModelPickerState(error = it.message.orEmpty()) })
    }
    val panel = settings.assistantModel?.model
    NavRow(
        title = stringResource(Res.string.proactive_settings_model),
        detail = own.summaryModel
            ?: panel?.let { stringResource(Res.string.proactive_settings_model_panel, it) }
            ?: stringResource(Res.string.proactive_settings_model_bot),
        icon = Lucide.Sparkles,
        onClick = { open = true },
    )
    if (own.summaryModel != null) {
        SwitchRow(
            title = stringResource(Res.string.proactive_settings_model_use_panel),
            detail = null,
            checked = false,
            onCheckedChange = { onUpdate { it.copy(proactive = it.proactive.copy(summaryModel = null, summaryProvider = null)) } },
        )
    }
    ModelSheet(
        visible = open,
        onDismiss = { open = false },
        state = ChatState(model = own.summaryModel ?: panel, provider = own.summaryProvider ?: settings.assistantModel?.provider),
        picker = picker,
        onRefresh = {},
        onSelectModel = { option ->
            onUpdate { it.copy(proactive = it.proactive.copy(summaryModel = option.id, summaryProvider = option.provider)) }
            open = false
        },
        onSelectEffort = {},
        onFast = {},
        note = stringResource(Res.string.proactive_settings_model_note),
        onSettings = onUpdate,
    )
}

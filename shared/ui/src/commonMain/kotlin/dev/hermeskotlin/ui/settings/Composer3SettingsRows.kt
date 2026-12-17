package dev.hermeskotlin.ui.settings

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import com.composables.icons.lucide.AlarmClock
import com.composables.icons.lucide.Binoculars
import com.composables.icons.lucide.BookMarked
import com.composables.icons.lucide.ListOrdered
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.Mic
import com.composables.icons.lucide.TextQuote
import dev.hermeskotlin.core.settings.AppSettings
import dev.hermeskotlin.ui.composer3.Composer3PromptsManager
import dev.hermeskotlin.ui.isDesktop
import dev.hermeskotlin.ui.resources.*
import org.jetbrains.compose.resources.stringResource

/**
 * Settings › Chat, the composer and message actions of round 3 (composer3): saved prompts, trigger phrases, the offer
 * to schedule a reminder, ranking the `/` list, swipe to quote and watcher suggestions.
 */
@Composable
internal fun Composer3SettingsRows(settings: AppSettings, onUpdate: ((AppSettings) -> AppSettings) -> Unit) {
    val c3 = settings.composer3
    var managing by rememberSaveable { mutableStateOf(false) }
    Divider()
    NavRow(
        title = stringResource(Res.string.composer3_prompts_title),
        detail = stringResource(Res.string.composer3_settings_prompts_detail, c3.savedPrompts.size),
        icon = Lucide.BookMarked,
        onClick = { managing = true },
    )
    Composer3PromptsManager(
        visible = managing,
        prompts = c3.savedPrompts,
        update = { change -> onUpdate { it.copy(composer3 = change(it.composer3)) } },
        onDismiss = { managing = false },
    )
    Divider()
    SwitchRow(
        title = stringResource(Res.string.composer3_settings_triggers),
        detail = stringResource(Res.string.composer3_settings_triggers_detail),
        checked = c3.spokenTriggers,
        onCheckedChange = { on -> onUpdate { it.copy(composer3 = it.composer3.copy(spokenTriggers = on)) } },
        icon = Lucide.Mic,
    )
    Divider()
    SwitchRow(
        title = stringResource(Res.string.composer3_settings_schedule),
        detail = stringResource(Res.string.composer3_settings_schedule_detail),
        checked = c3.scheduleDetect,
        onCheckedChange = { on -> onUpdate { it.copy(composer3 = it.composer3.copy(scheduleDetect = on)) } },
        icon = Lucide.AlarmClock,
    )
    Divider()
    SwitchRow(
        title = stringResource(Res.string.composer3_settings_watch),
        detail = stringResource(Res.string.composer3_settings_watch_detail),
        checked = c3.suggestWatchers,
        onCheckedChange = { on -> onUpdate { it.copy(composer3 = it.composer3.copy(suggestWatchers = on)) } },
        icon = Lucide.Binoculars,
    )
    Divider()
    SwitchRow(
        title = stringResource(Res.string.composer3_settings_rank),
        detail = stringResource(Res.string.composer3_settings_rank_detail),
        checked = c3.rankSlash,
        onCheckedChange = { on -> onUpdate { it.copy(composer3 = it.composer3.copy(rankSlash = on, slashUses = if (on) it.composer3.slashUses else emptyMap())) } },
        icon = Lucide.ListOrdered,
    )
    if (!isDesktop) {
        Divider()
        SwitchRow(
            title = stringResource(Res.string.composer3_settings_swipe),
            detail = stringResource(Res.string.composer3_settings_swipe_detail),
            checked = c3.swipeToQuote,
            onCheckedChange = { on -> onUpdate { it.copy(composer3 = it.composer3.copy(swipeToQuote = on)) } },
            icon = Lucide.TextQuote,
        )
    }
}

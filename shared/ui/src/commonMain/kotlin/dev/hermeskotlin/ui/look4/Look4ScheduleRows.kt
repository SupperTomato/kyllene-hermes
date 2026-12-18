package dev.hermeskotlin.ui.look4

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.composables.icons.lucide.*
import com.composeunstyled.Text
import com.composeunstyled.theme.Theme
import dev.hermeskotlin.core.look4.Look4Slots
import dev.hermeskotlin.core.look4.withLook4SlotStart
import dev.hermeskotlin.core.look4.withLook4SlotTheme
import dev.hermeskotlin.core.phone.clockTime
import dev.hermeskotlin.core.settings.*
import dev.hermeskotlin.designsystem.*
import dev.hermeskotlin.designsystem.components.*
import dev.hermeskotlin.ui.resources.*
import dev.hermeskotlin.ui.settings.Divider
import dev.hermeskotlin.ui.settings.SwitchRow
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.stringResource

@Composable
internal fun Look4ScheduleRows(settings: AppSettings, onUpdate: ((AppSettings) -> AppSettings) -> Unit) {
    val schedule = settings.look4
    val saved = settings.appearance3.savedThemes
    SwitchRow(
        title = stringResource(Res.string.look4_schedule_use),
        detail = stringResource(when {
            settings.eInk4.enabled -> Res.string.look4_schedule_eink
            saved.isEmpty() -> Res.string.look4_schedule_empty
            else -> Res.string.look4_schedule_detail
        }),
        checked = schedule.schedule,
        onCheckedChange = { enabled -> onUpdate { it.copy(look4 = it.look4.copy(schedule = enabled, appliedPart = "")) } },
        icon = Lucide.Clock,
    )
    if (!schedule.schedule || saved.isEmpty()) return
    for (slot in schedule.slots) {
        val label = when (slot.id) {
            Look4Slots.MORNING -> stringResource(Res.string.look4_schedule_morning)
            Look4Slots.EVENING -> stringResource(Res.string.look4_schedule_evening)
            Look4Slots.NIGHT -> stringResource(Res.string.look4_schedule_night)
            else -> continue
        }
        val noTheme = stringResource(Res.string.look4_schedule_skip)
        val selected = saved.firstOrNull { it.id == slot.themeId }
        var menu by remember(slot.id) { mutableStateOf(false) }
        var time by remember(slot.id) { mutableStateOf(false) }
        Divider()
        Row(
            Modifier.fillMaxWidth().heightIn(min = 52.dp).padding(horizontal = 12.dp, vertical = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(label, Modifier.weight(1f), style = Theme[typography][body], color = Theme[colors][text], overflow = TextOverflow.Ellipsis, maxLines = 2)
            Button(clockTime(slot.startMinute), size = ButtonSize.Small, variant = ButtonVariant.Outline, onClick = { time = true })
            DropdownMenu(
                expanded = menu,
                onExpandedChange = { menu = it },
                items = {
                    MenuChoice(noTheme, Lucide.Minus, selected == null, onClick = {
                        menu = false
                        onUpdate { it.withLook4SlotTheme(slot.id, "") }
                    })
                    saved.forEach { theme ->
                        MenuChoice(theme.name, Lucide.Paintbrush, selected == theme, onClick = {
                            menu = false
                            onUpdate { it.withLook4SlotTheme(slot.id, theme.id) }
                        })
                    }
                },
            ) {
                val name = selected?.name ?: noTheme
                Button(
                    if (name.length > 13) name.take(12) + "…" else name,
                    onClick = { menu = true },
                    modifier = Modifier.width(118.dp),
                    accessibleLabel = name,
                    size = ButtonSize.Small,
                    variant = ButtonVariant.Outline,
                    trailingIcon = Lucide.ChevronDown,
                )
            }
        }
        if (time) Look4ScheduleTime(label, slot.startMinute, onDismiss = { time = false }) { minute ->
            onUpdate { it.withLook4SlotStart(slot.id, minute) }
            time = false
        }
    }
}

@Composable
internal fun Look4ScheduleTime(label: String, initialMinute: Int, onDismiss: () -> Unit, onSet: (Int) -> Unit) {
    var minute by remember(initialMinute) { mutableIntStateOf(initialMinute.mod(1440)) }
    Dialog(
        visible = true,
        onDismissRequest = onDismiss,
        title = label,
        actions = {
            Button(stringResource(Res.string.common_cancel), onClick = onDismiss, variant = ButtonVariant.Ghost, size = ButtonSize.Small)
            Button(stringResource(Res.string.phone_quiet_set), onClick = { onSet(minute) }, size = ButtonSize.Small)
        },
    ) {
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Look4TimeStep(minute / 60, 1, 24, Res.string.phone_later_hour, Res.string.phone_earlier_hour) { minute = it * 60 + minute % 60 }
            Text(":", style = Theme[typography][display], color = Theme[colors][textSecondary], modifier = Modifier.padding(horizontal = 4.dp))
            Look4TimeStep(minute % 60, 5, 60, Res.string.phone_later_minutes, Res.string.phone_earlier_minutes) { minute = minute / 60 * 60 + it }
        }
    }
}

@Composable
private fun Look4TimeStep(value: Int, step: Int, wrap: Int, more: StringResource, less: StringResource, onChange: (Int) -> Unit) {
    val ink = Theme[colors][accentText]
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        IconButton(Lucide.ChevronUp, stringResource(more), tint = ink, iconSize = 26.dp, onClick = { onChange((value + step).mod(wrap)) })
        Text(value.toString().padStart(2, '0'), style = Theme[typography][display], color = Theme[colors][text])
        IconButton(Lucide.ChevronDown, stringResource(less), tint = ink, iconSize = 26.dp, onClick = { onChange((value - step).mod(wrap)) })
    }
}

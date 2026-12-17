package dev.hermeskotlin.ui.settings

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.composables.icons.lucide.ChevronDown
import com.composables.icons.lucide.Hourglass
import com.composables.icons.lucide.Lucide
import com.composeunstyled.Text
import com.composeunstyled.UnstyledIcon
import com.composeunstyled.theme.Theme
import dev.hermeskotlin.core.settings.AppSettings
import dev.hermeskotlin.core.settings.VoicePause
import dev.hermeskotlin.designsystem.*
import dev.hermeskotlin.designsystem.components.*
import dev.hermeskotlin.ui.resources.*
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.stringResource

/** Settings › Voice › Pause before sending: how long a pause ends a spoken turn, from 1.25 s to 8 s. */
@Composable
internal fun Listening2PauseRow(settings: AppSettings, onUpdate: ((AppSettings) -> AppSettings) -> Unit) {
    val title = stringResource(Res.string.settings_voice_pause)
    val detail = stringResource(Res.string.settings_voice_pause_detail)
    val labels = VoicePause.entries.associateWith { stringResource(listening2PauseLabel(it)) }
    if (!settingShown(title, detail, *labels.values.toTypedArray())) return
    var open by remember { mutableStateOf(false) }
    DropdownMenu(
        expanded = open,
        onExpandedChange = { open = it },
        items = {
            for (pause in VoicePause.entries) {
                MenuChoice(labels.getValue(pause), Lucide.Hourglass, selected = pause == settings.voicePause, onClick = {
                    onUpdate { it.copy(voicePause = pause) }
                })
            }
        },
    ) {
        Row(
            Modifier.fillMaxWidth().heightIn(min = 56.dp).clickable { open = true }.padding(horizontal = 14.dp, vertical = 13.dp),
            horizontalArrangement = Arrangement.spacedBy(14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconTile(Lucide.Hourglass)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
                Text(title, style = Theme[typography][body], color = Theme[colors][text])
                Text(labels.getValue(settings.voicePause), style = Theme[typography][bodySmall], color = Theme[colors][textSecondary])
                Text(detail, style = Theme[typography][bodySmall], color = Theme[colors][textTertiary])
            }
            UnstyledIcon(Lucide.ChevronDown, contentDescription = null, tint = Theme[colors][textTertiary], modifier = Modifier.size(16.dp))
        }
    }
}

/** How a pause is named in the menu, with its seconds. */
internal fun listening2PauseLabel(pause: VoicePause): StringResource = when (pause) {
    VoicePause.Short -> Res.string.listen2_pause_short
    VoicePause.Normal -> Res.string.listen2_pause_normal
    VoicePause.Long -> Res.string.listen2_pause_long
    VoicePause.Patient -> Res.string.listen2_pause_patient
    VoicePause.VeryPatient -> Res.string.listen2_pause_very_patient
}

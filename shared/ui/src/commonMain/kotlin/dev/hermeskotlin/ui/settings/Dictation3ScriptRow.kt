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
import com.composables.icons.lucide.Languages
import com.composables.icons.lucide.Lucide
import com.composeunstyled.Text
import com.composeunstyled.UnstyledIcon
import com.composeunstyled.theme.Theme
import dev.hermeskotlin.core.settings.AppSettings
import dev.hermeskotlin.core.voice.ChineseScript
import dev.hermeskotlin.core.voice.chineseScriptOf
import dev.hermeskotlin.designsystem.*
import dev.hermeskotlin.designsystem.components.*
import dev.hermeskotlin.ui.resources.*
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.stringResource

/** What the test converts: Traditional and Simplified mixed, as a recognizer can write them. */
internal const val DICT3_SCRIPT_SAMPLE = "我們今天說話，这个软件听写"

/**
 * Settings › Voice › Chinese script: As spoken, Simplified or Traditional, as a menu, and Try it to see the sample
 * converted the way dictation's words will be (or that this device can't convert).
 */
@Composable
internal fun Dictation3ScriptRow(settings: AppSettings, onUpdate: ((AppSettings) -> AppSettings) -> Unit) {
    val title = stringResource(Res.string.dict3_zh_title)
    val detail = stringResource(Res.string.dict3_zh_detail)
    val labels = ChineseScript.entries.associateWith { stringResource(dictation3ScriptLabel(it)) }
    if (!settingShown(title, detail, *labels.values.toTypedArray())) return
    val script = settings.dictation3.chineseScript
    var open by remember { mutableStateOf(false) }
    var tried by remember(script) { mutableStateOf<String?>(null) }
    val unavailable = stringResource(Res.string.dict3_zh_unavailable)
    Divider()
    DropdownMenu(
        expanded = open,
        onExpandedChange = { open = it },
        items = {
            for (choice in ChineseScript.entries) {
                MenuChoice(labels.getValue(choice), Lucide.Languages, selected = choice == script, onClick = {
                    onUpdate { it.copy(dictation3 = it.dictation3.copy(chineseScript = choice)) }
                })
            }
        },
    ) {
        Row(
            Modifier.fillMaxWidth().heightIn(min = 56.dp).clickable { open = true }.padding(horizontal = 14.dp, vertical = 13.dp),
            horizontalArrangement = Arrangement.spacedBy(14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconTile(Lucide.Languages)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
                Text(title, style = Theme[typography][body], color = Theme[colors][text])
                Text(labels.getValue(script), style = Theme[typography][bodySmall], color = Theme[colors][textSecondary])
                Text(detail, style = Theme[typography][bodySmall], color = Theme[colors][textTertiary])
            }
            UnstyledIcon(Lucide.ChevronDown, contentDescription = null, tint = Theme[colors][textTertiary], modifier = Modifier.size(16.dp))
        }
    }
    if (script != ChineseScript.AsSpoken) {
        Row(
            Modifier.fillMaxWidth().padding(start = 14.dp, end = 14.dp, bottom = 10.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Button(stringResource(Res.string.dict3_zh_try), onClick = {
                val converted = chineseScriptOf(DICT3_SCRIPT_SAMPLE, script)
                tried = if (converted == DICT3_SCRIPT_SAMPLE) unavailable else "$DICT3_SCRIPT_SAMPLE → $converted"
            }, variant = ButtonVariant.Secondary, size = ButtonSize.Small)
            tried?.let { Text(it, Modifier.weight(1f), style = Theme[typography][bodySmall], color = Theme[colors][textSecondary]) }
        }
    }
}

internal fun dictation3ScriptLabel(script: ChineseScript): StringResource = when (script) {
    ChineseScript.AsSpoken -> Res.string.dict3_zh_as_spoken
    ChineseScript.Simplified -> Res.string.dict3_zh_simplified
    ChineseScript.Traditional -> Res.string.dict3_zh_traditional
}

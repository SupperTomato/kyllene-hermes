package dev.hermeskotlin.ui.settings

import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.composables.icons.lucide.ArrowUpDown
import com.composables.icons.lucide.ListTree
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.Pin
import com.composables.icons.lucide.Send
import com.composables.icons.lucide.Trash2
import com.composables.icons.lucide.WandSparkles
import com.composeunstyled.Text
import com.composeunstyled.theme.Theme
import dev.hermeskotlin.core.replyformats.ReplyFormatSpec
import dev.hermeskotlin.core.replyformats.ReplyFormats
import dev.hermeskotlin.core.settings.AppSettings
import dev.hermeskotlin.core.settings.Replies4Settings
import dev.hermeskotlin.designsystem.*
import dev.hermeskotlin.ui.replycards.layoutIcon
import dev.hermeskotlin.ui.replycards.layoutName
import dev.hermeskotlin.ui.replycards.rememberReplyFormatKeeper
import dev.hermeskotlin.ui.replycards.rememberReplyFormatSyncWords
import dev.hermeskotlin.ui.resources.*
import org.jetbrains.compose.resources.stringResource

/**
 * Settings › Chat, reply rendering of round 4 (replies4): sortable tables, the pinned first column, JSON as a tree, and
 * reply formats with the list of approved ones (each on or off, removable) and "Tell Hermes", which hands each
 * profile's formats to the gateway's kyllene-reply-cards plugin. Each row starts with its divider.
 */
@Composable
internal fun Replies4SettingsRows(settings: AppSettings, onUpdate: ((AppSettings) -> AppSettings) -> Unit) {
    val r = settings.replies4
    fun set(change: (Replies4Settings) -> Replies4Settings) = onUpdate { it.copy(replies4 = change(it.replies4)) }
    Divider()
    SwitchRow(
        title = stringResource(Res.string.replies4_settings_tables),
        detail = stringResource(Res.string.replies4_settings_tables_detail),
        checked = r.sortableTables,
        onCheckedChange = { on -> set { it.copy(sortableTables = on) } },
        icon = Lucide.ArrowUpDown,
    )
    Divider()
    SwitchRow(
        title = stringResource(Res.string.replies4_settings_pin),
        detail = stringResource(Res.string.replies4_settings_pin_detail),
        checked = r.pinFirstColumn,
        onCheckedChange = { on -> set { it.copy(pinFirstColumn = on) } },
        icon = Lucide.Pin,
    )
    Divider()
    SwitchRow(
        title = stringResource(Res.string.replies4_settings_json),
        detail = stringResource(Res.string.replies4_settings_json_detail),
        checked = r.jsonTree,
        onCheckedChange = { on -> set { it.copy(jsonTree = on) } },
        icon = Lucide.ListTree,
    )
    Divider()
    SwitchRow(
        title = stringResource(Res.string.replies4_settings_formats),
        detail = stringResource(Res.string.replies4_settings_formats_detail),
        checked = r.replyFormats,
        onCheckedChange = { on -> set { it.copy(replyFormats = on) } },
        icon = Lucide.WandSparkles,
    )
    if (!r.replyFormats) return
    val builtIn = stringResource(Res.string.replies4_settings_formats_builtin)
    for (spec in ReplyFormats.BUILT_IN) {
        Divider()
        SwitchRow(
            title = spec.name,
            detail = "$builtIn · ${layoutName(spec.layout)}",
            checked = spec.id !in r.disabledBuiltInFormats,
            onCheckedChange = { on ->
                set { s -> s.copy(disabledBuiltInFormats = if (on) s.disabledBuiltInFormats - spec.id else (s.disabledBuiltInFormats + spec.id).distinct()) }
            },
            icon = layoutIcon(spec.layout),
        )
    }
    for (spec in r.formats) {
        Divider()
        SwitchRow(
            title = spec.name,
            detail = listOf(layoutName(spec.layout), whereKept(spec)).filter { it.isNotEmpty() }.joinToString(" · "),
            checked = spec.enabled,
            onCheckedChange = { on -> set { s -> s.copy(formats = s.formats.map { if (it.id == spec.id && it.key == spec.key) it.copy(enabled = on) else it }) } },
            icon = layoutIcon(spec.layout),
        )
        ActionRow(stringResource(Res.string.replies4_settings_format_remove, spec.name), Lucide.Trash2) {
            set { s -> s.copy(formats = s.formats.filterNot { it.id == spec.id && it.key == spec.key }) }
        }
    }
    if (r.formats.isEmpty()) {
        Divider()
        Text(
            stringResource(Res.string.replies4_settings_formats_none),
            style = Theme[typography][caption],
            color = Theme[colors][textTertiary],
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
        )
    }
    // Telling the gateway needs the app's objects; Settings drawn without them (tests, the desktop warm-up) skip it.
    val keeper = rememberReplyFormatKeeper() ?: return
    val keys = r.formats.map { it.key }.distinct()
    if (keys.isEmpty()) return
    val scope = rememberCoroutineScope()
    val words = rememberReplyFormatSyncWords()
    var told by remember { mutableStateOf<String?>(null) }
    Divider()
    ActionRow(stringResource(Res.string.replies4_settings_formats_tell), Lucide.Send) {
        told = null
        keys.forEach { key -> keeper.tell(key, scope) { told = words.say(it) } }
    }
    told?.let { Text(it, style = Theme[typography][caption], color = Theme[colors][textSecondary], modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp)) }
}

/** Where a format is kept: its gateway's host, and the profile when it isn't the gateway's own. */
private fun whereKept(spec: ReplyFormatSpec): String {
    val (gateway, profile) = ReplyFormats.splitKey(spec.key)
    val host = gateway.substringAfter("://").substringBefore('/').substringAfterLast('@')
    return listOfNotNull(host.takeIf { it.isNotEmpty() }, profile).joinToString(" · ")
}

package dev.hermeskotlin.ui.settings

import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.Play
import com.composables.icons.lucide.Wrench
import com.composeunstyled.Text
import com.composeunstyled.theme.Theme
import dev.hermeskotlin.core.phone.PhoneTool
import dev.hermeskotlin.core.phone.access.PhoneAgentAccess
import dev.hermeskotlin.core.phone.tools3.PhoneTools3
import dev.hermeskotlin.core.settings.AppSettings
import dev.hermeskotlin.designsystem.*
import dev.hermeskotlin.ui.resources.*
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.stringResource

/*
 * Settings → Phone tools for the round-3 tools: each tool's name, what it does and its icon by its switch, the choices
 * a tool has under it once on, the page's own sections, and the grants on an agent's access page. Called from
 * PhoneToolsScreen.kt and PhoneAccessSettings.kt with one line each.
 */

internal val PhoneTool.tools3TitleRes: StringResource
    get() = when (this) {
        PhoneTool.Media -> Res.string.pt3_tool_media
        else -> Res.string.settings_phone_tools
    }

internal val PhoneTool.tools3DetailRes: StringResource
    get() = when (this) {
        PhoneTool.Media -> Res.string.pt3_tool_media_detail
        else -> Res.string.settings_phone_tools
    }

internal val PhoneTool.tools3Icon: ImageVector
    get() = when (this) {
        PhoneTool.Media -> Lucide.Play
        else -> Lucide.Wrench
    }

/** What [tool] lets the user choose under its switch, once it's on (an empty call for a tool with nothing more). */
@Composable
internal fun PhoneTools3ToolRows(tool: PhoneTool, settings: AppSettings, onSettings: ((AppSettings) -> AppSettings) -> Unit) {
    when (tool) {
        else -> Unit
    }
}

/** The page's round-3 sections, under the tools. */
@Composable
internal fun PhoneTools3Sections(settings: AppSettings, onSettings: ((AppSettings) -> AppSettings) -> Unit) {
}

/**
 * On an agent's access page: Kyllene's own round-3 tools, each given to this agent or not. Like the other grants,
 * one only counts while its tool is switched on.
 */
@Composable
internal fun PhoneTools3AgentGrants(agent: PhoneAgentAccess, enabled: Set<PhoneTool>, onChange: (PhoneAgentAccess) -> Unit) {
    Section(stringResource(Res.string.pt3_agent_section)) {
        PhoneTools3.TOOLS.forEachIndexed { i, tool ->
            val grant = PhoneTools3.grantFor(tool) ?: return@forEachIndexed
            if (i > 0) Divider()
            SwitchRow(
                title = stringResource(tool.titleRes),
                detail = if (tool !in enabled) stringResource(Res.string.p3access_tool_off, stringResource(tool.titleRes)) else stringResource(tool.detailRes),
                checked = grant in agent.grants,
                onCheckedChange = { on -> onChange(agent.copy(grants = if (on) agent.grants + grant else agent.grants - grant)) },
                icon = tool.icon,
            )
        }
    }
    Text(
        stringResource(Res.string.pt3_agent_note),
        style = Theme[typography][bodySmall],
        color = Theme[colors][textTertiary],
        modifier = Modifier.padding(horizontal = 6.dp),
    )
}

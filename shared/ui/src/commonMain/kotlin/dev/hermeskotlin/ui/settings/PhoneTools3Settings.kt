package dev.hermeskotlin.ui.settings

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.Video
import com.composables.icons.lucide.Wifi
import com.composables.icons.lucide.Send
import com.composables.icons.lucide.PhoneIncoming
import com.composables.icons.lucide.Images
import com.composables.icons.lucide.Zap
import com.composables.icons.lucide.Megaphone
import com.composables.icons.lucide.Play
import com.composables.icons.lucide.ShieldCheck
import com.composables.icons.lucide.SquareMousePointer
import com.composables.icons.lucide.SlidersHorizontal
import com.composables.icons.lucide.Wrench
import dev.hermeskotlin.core.settings.PhoneTools3Settings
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
        PhoneTool.Speak -> Res.string.pt3_tool_speak
        PhoneTool.Intent -> Res.string.pt3_tool_intent
        PhoneTool.Photos -> Res.string.pt3_tool_photos
        PhoneTool.CallLog -> Res.string.pt3_tool_calllog
        PhoneTool.Compose -> Res.string.pt3_tool_compose
        PhoneTool.Wifi -> Res.string.pt3_tool_wifi
        PhoneTool.ScreenRecord -> Res.string.pt3_tool_screenrec
        PhoneTool.LunaSettings -> Res.string.ea3_tool_settings
        // Round 4 (Messages4Settings.kt).
        else -> phoneControl4TitleRes(this) ?: messages4TitleRes(this) ?: phoneTools4TitleRes(this) ?: Res.string.settings_phone_tools
    }

internal val PhoneTool.tools3DetailRes: StringResource
    get() = when (this) {
        PhoneTool.Media -> Res.string.pt3_tool_media_detail
        PhoneTool.Speak -> Res.string.pt3_tool_speak_detail
        PhoneTool.Intent -> Res.string.pt3_tool_intent_detail
        PhoneTool.Photos -> Res.string.pt3_tool_photos_detail
        PhoneTool.CallLog -> Res.string.pt3_tool_calllog_detail
        PhoneTool.Compose -> Res.string.pt3_tool_compose_detail
        PhoneTool.Wifi -> Res.string.pt3_tool_wifi_detail
        PhoneTool.ScreenRecord -> Res.string.pt3_tool_screenrec_detail
        PhoneTool.LunaSettings -> Res.string.ea3_tool_settings_detail
        else -> phoneControl4DetailRes(this) ?: messages4DetailRes(this) ?: phoneTools4DetailRes(this) ?: Res.string.settings_phone_tools
    }

internal val PhoneTool.tools3Icon: ImageVector
    get() = when (this) {
        PhoneTool.Media -> Lucide.Play
        PhoneTool.Speak -> Lucide.Megaphone
        PhoneTool.Intent -> Lucide.Zap
        PhoneTool.Photos -> Lucide.Images
        PhoneTool.CallLog -> Lucide.PhoneIncoming
        PhoneTool.Compose -> Lucide.Send
        PhoneTool.Wifi -> Lucide.Wifi
        PhoneTool.ScreenRecord -> Lucide.Video
        PhoneTool.LunaSettings -> Lucide.SlidersHorizontal
        else -> phoneControl4Icon(this) ?: messages4Icon(this) ?: phoneTools4Icon(this) ?: Lucide.Wrench
    }

/** What [tool] lets the user choose under its switch, once it's on (an empty call for a tool with nothing more). */
@Composable
internal fun PhoneTools3ToolRows(tool: PhoneTool, settings: AppSettings, onSettings: ((AppSettings) -> AppSettings) -> Unit) {
    val platform = rememberPhoneTools3Platform()
    fun change(edit: (PhoneTools3Settings) -> PhoneTools3Settings) = onSettings { it.copy(phoneTools3 = edit(it.phoneTools3)) }
    val mine = settings.phoneTools3
    when (tool) {
        PhoneTool.Alarms -> {
            Divider()
            SubSwitch(
                title = stringResource(Res.string.pt3_alarms_in_app_title),
                detail = stringResource(Res.string.pt3_alarms_in_app_detail),
                checked = mine.alarmsInApp,
            ) { on ->
                change { it.copy(alarmsInApp = on) }
                // Asked for only now, when the user chose it.
                if (on && platform.missing(PhoneTools3Need.ExactAlarms)) platform.request(PhoneTools3Need.ExactAlarms)
            }
            if (mine.alarmsInApp) {
                NeedRow(platform, PhoneTools3Need.ExactAlarms, Res.string.pt3_alarms_allow_exact)
                NeedRow(platform, PhoneTools3Need.FullScreen, Res.string.pt3_alarms_allow_full_screen)
            }
        }
        PhoneTool.Compose -> {
            Divider()
            SubSwitch(
                title = stringResource(Res.string.pt3_compose_call_direct_title),
                detail = stringResource(Res.string.pt3_compose_call_direct_detail),
                checked = mine.callDirect,
            ) { on ->
                change { it.copy(callDirect = on) }
                if (on && platform.missing(PhoneTools3Need.CallPhone)) platform.request(PhoneTools3Need.CallPhone)
            }
            if (mine.callDirect) NeedRow(platform, PhoneTools3Need.CallPhone, Res.string.pt3_compose_allow_call)
            Divider()
            SubSwitch(
                title = stringResource(Res.string.pt3_compose_sms_direct_title),
                detail = stringResource(Res.string.pt3_compose_sms_direct_detail),
                checked = mine.smsDirect,
            ) { on ->
                change { it.copy(smsDirect = on) }
                if (on && platform.missing(PhoneTools3Need.SendSms)) platform.request(PhoneTools3Need.SendSms)
            }
            if (mine.smsDirect) NeedRow(platform, PhoneTools3Need.SendSms, Res.string.pt3_compose_allow_sms)
        }
        PhoneTool.Intent -> {
            Divider()
            PhoneTools3Allowlist(mine.intentAllow) { list -> change { it.copy(intentAllow = list) } }
        }
        // Round 4: screen control's page (PhoneControl4Settings.kt).
        PhoneTool.Control -> PhoneControl4ToolRows(tool)
        // Round 4: the way to Messages and notifications (Messages4Settings.kt); phonetools4's (PhoneTools4Settings.kt).
        else -> {
            Messages4ToolRows(tool)
            PhoneTools4ToolRows(tool, settings, onSettings)
        }
    }
}

/** The approval switch's words for the round-3 tools that read something and ask first; null for the others. */
internal fun tools3ApprovalTitle(tool: PhoneTool): StringResource? = when (tool) {
    PhoneTool.Photos -> Res.string.pt3_approval_photos
    PhoneTool.CallLog -> Res.string.pt3_approval_calllog
    else -> messages4ApprovalTitle(tool)
}

/** A choice under a tool's switch, set in like the approval switch. */
@Composable
private fun SubSwitch(title: String, detail: String?, checked: Boolean, onChange: (Boolean) -> Unit) {
    Box(Modifier.padding(start = 46.dp)) {
        SwitchRow(title = title, titleColor = Theme[colors][textSecondary], detail = detail, checked = checked, onCheckedChange = onChange)
    }
}

/** Allow [need], while Android still needs it. */
@Composable
private fun NeedRow(platform: PhoneTools3Platform, need: PhoneTools3Need, label: StringResource) {
    if (!platform.missing(need)) return
    Divider()
    ActionRow(stringResource(label), Lucide.ShieldCheck) { platform.request(need) }
}

/** The page's round-3 sections, under the tools. */
@Composable
internal fun PhoneTools3Sections(settings: AppSettings, onSettings: ((AppSettings) -> AppSettings) -> Unit) {
    Section(stringResource(Res.string.pt3_tiles_section)) {
        SwitchRow(
            title = stringResource(Res.string.pt3_tiles_title),
            detail = stringResource(Res.string.pt3_tiles_detail),
            checked = settings.phoneTools3.actionTiles,
            onCheckedChange = { on -> onSettings { it.copy(phoneTools3 = it.phoneTools3.copy(actionTiles = on)) } },
            icon = Lucide.SquareMousePointer,
        )
    }
}

/**
 * On an agent's access page: Luna's own round-3 tools, each given to this agent or not. Like the other grants,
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

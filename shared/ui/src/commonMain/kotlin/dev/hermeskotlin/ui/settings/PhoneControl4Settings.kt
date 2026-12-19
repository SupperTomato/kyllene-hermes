package dev.hermeskotlin.ui.settings

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import com.composables.icons.lucide.CircleCheck
import com.composables.icons.lucide.CircleStop
import com.composables.icons.lucide.Power
import com.composables.icons.lucide.ShieldAlert
import dev.hermeskotlin.designsystem.*
import dev.hermeskotlin.designsystem.components.*
import com.composables.icons.lucide.Camera
import com.composables.icons.lucide.ChevronDown
import com.composables.icons.lucide.ChevronUp
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.MousePointerClick
import com.composables.icons.lucide.ShieldCheck
import com.composables.icons.lucide.SlidersHorizontal
import com.composables.icons.lucide.SquareMousePointer
import com.composables.icons.lucide.SquareTerminal
import com.composables.icons.lucide.Timer
import com.composables.icons.lucide.TriangleAlert
import com.composeunstyled.Text
import com.composeunstyled.UnstyledIcon
import com.composeunstyled.theme.Theme
import dev.hermeskotlin.core.phone.PhoneTool
import dev.hermeskotlin.core.phonecontrol4.ControlSession
import dev.hermeskotlin.core.phonecontrol4.PhoneControl4Device
import dev.hermeskotlin.core.phonecontrol4.PhoneControl4Settings
import dev.hermeskotlin.core.phonecontrol4.ShizukuState
import dev.hermeskotlin.core.settings.*
import dev.hermeskotlin.ui.PlatformBackHandler
import dev.hermeskotlin.ui.components.ScreenScaffold
import dev.hermeskotlin.ui.isDesktop
import dev.hermeskotlin.ui.resources.*
import kotlinx.coroutines.delay
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.stringResource

/** Whether Settings › Phone › Screen control is open; the settings page draws it over itself. */
internal object PhoneControl4Nav {
    var open by mutableStateOf(false)
}

private fun (((AppSettings) -> AppSettings) -> Unit).pc4(change: (PhoneControl4Settings) -> PhoneControl4Settings) =
    this { it.copy(phoneControl4 = change(it.phoneControl4)) }

/** The phone's side of screen control, when the app registered it (null on the desktop, in previews and tests). */
private fun phoneControl4Device(): PhoneControl4Device? = runCatching {
    org.koin.mp.KoinPlatform.getKoinOrNull()?.getOrNull<PhoneControl4Device>()
}.getOrNull()

/** The row in Settings › Phone that opens [PhoneControl4SettingsView]. Phone only. */
@Composable
internal fun PhoneControl4SettingsEntry(settings: AppSettings) {
    if (isDesktop) return
    val own = settings.phoneControl4
    Divider()
    NavRow(
        title = stringResource(Res.string.pc4ui_title),
        detail = if (!own.anyWay) stringResource(Res.string.pc4ui_entry_off) else stringResource(Res.string.pc4ui_entry_on, stringResource(phoneControl4WayName(own))),
        icon = Lucide.MousePointerClick,
        onClick = { PhoneControl4Nav.open = true },
    )
}

private fun phoneControl4WayName(own: PhoneControl4Settings): StringResource = when {
    own.accessibility && own.shizuku -> Res.string.pc4ui_way_both
    own.shizuku -> Res.string.pc4ui_way_shizuku
    else -> Res.string.pc4ui_way_service
}

/** The page, over the settings page while [PhoneControl4Nav.open]. */
@Composable
internal fun PhoneControl4SettingsOverlay(settings: AppSettings, onUpdate: ((AppSettings) -> AppSettings) -> Unit) {
    if (!PhoneControl4Nav.open || isDesktop) return
    PlatformBackHandler(enabled = true) { PhoneControl4Nav.open = false }
    val device = remember { phoneControl4Device() }
    // Android's settings and Shizuku change behind the page's back: looked at again every second while it's open.
    var tick by remember { mutableIntStateOf(0) }
    LaunchedEffect(Unit) {
        while (true) {
            delay(1_000)
            tick++
        }
    }
    val session by (device?.sessions?.active ?: remember { kotlinx.coroutines.flow.MutableStateFlow<ControlSession?>(null) }).collectAsState()
    PhoneControl4SettingsView(
        settings, onUpdate,
        phone = device?.let { remember(tick) { PhoneControl4PhoneState.of(it) } },
        session = session,
        now = remember(tick) { kotlin.time.Clock.System.now().toEpochMilliseconds() },
        onBack = { PhoneControl4Nav.open = false },
    )
}

/** What the page shows of the phone at one moment, and what its buttons do. */
internal data class PhoneControl4PhoneState(
    val serviceOn: Boolean,
    val shizuku: ShizukuState,
    val openAccessibility: () -> Unit = {},
    val requestShizuku: () -> Unit = {},
    val openShizuku: () -> Unit = {},
    val stop: () -> Unit = {},
    val apps: suspend () -> List<Pair<String, String>> = { emptyList() },
) {
    companion object {
        fun of(device: PhoneControl4Device) = PhoneControl4PhoneState(
            serviceOn = device.serviceOn(),
            shizuku = device.shizukuState(),
            openAccessibility = device::openAccessibilitySettings,
            requestShizuku = device::requestShizuku,
            openShizuku = device::openShizuku,
            stop = device::stop,
            apps = device::apps,
        )
    }
}

/**
 * Settings › Phone › Screen control: whether and how Hermes may drive the phone's screen. Every part is off until turned
 * on, says what it does and with whom, and shows how to turn it off. The safeguards (the apps it never touches, what
 * each session asks) come before the switches that open a way to the screen; the riskier switches carry a mark.
 * Stateless, so previews can draw it ([phone] null draws no phone rows).
 */
@Composable
internal fun PhoneControl4SettingsView(
    settings: AppSettings,
    onUpdate: ((AppSettings) -> AppSettings) -> Unit,
    phone: PhoneControl4PhoneState?,
    session: ControlSession?,
    now: Long,
    onBack: () -> Unit,
) {
    val own = settings.phoneControl4
    val toolOn = PhoneTool.Control.id in settings.phoneToolsOn
    ScreenScaffold(title = stringResource(Res.string.pc4ui_title), onBack = onBack, titleMaxLines = 2) {
        LunaSettingsLook(target = null) {
            Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(20.dp)) {
                // ---- A session running now, with Stop: the clearest control on the page ----
                if (session != null) {
                    LunaGroup(null) {
                        Row(
                            Modifier.fillMaxWidth().padding(horizontal = PolishEdge, vertical = 14.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Text(stringResource(Res.string.pc4ui_running), style = Theme[typography][body].copy(fontWeight = FontWeight.SemiBold), color = Theme[colors][text])
                                val minutes = (((session.endsAt - now).coerceAtLeast(0) + 59_999) / 60_000).toInt()
                                Text(
                                    stringResource(Res.string.pc4ui_running_detail, minutes, session.steps),
                                    style = Theme[typography][bodySmall],
                                    color = Theme[colors][textSecondary],
                                )
                            }
                            Button(
                                stringResource(Res.string.pc4ui_stop),
                                onClick = { phone?.stop?.invoke() },
                                variant = ButtonVariant.Danger,
                                size = ButtonSize.Large,
                                leadingIcon = Lucide.CircleStop,
                            )
                        }
                    }
                }

                // ---- What this page is, in one line, and how to turn it all off ----
                LunaGroup(null) {
                    Column(Modifier.fillMaxWidth().padding(horizontal = PolishEdge, vertical = 14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(stringResource(Res.string.p6_pc4_lead), style = Theme[typography][body].copy(fontWeight = FontWeight.SemiBold), color = Theme[colors][text])
                        PolishLine(Lucide.Power, stringResource(Res.string.p6_pc4_off), Theme[colors][text])
                        Text(stringResource(Res.string.pc4ui_note), style = Theme[typography][bodySmall], color = Theme[colors][textSecondary])
                    }
                }

                if (!toolOn && own.anyWay) LunaGroup(null) { Pc4Note(stringResource(Res.string.pc4ui_tool_off), needed = true) }

                // ---- The safeguards: apps it never touches ----
                PolishGroup(stringResource(Res.string.pc4ui_section_apps)) {
                    Column(Modifier.fillMaxWidth().padding(horizontal = PolishEdge, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(stringResource(Res.string.p6_pc4_kept_title), style = Theme[typography][label], color = Theme[colors][textSecondary])
                        for (kept in Pc4AlwaysKeptOut) Pc4Bullet(stringResource(kept))
                    }
                    Divider()
                    Pc4AppPicker(own.blockedApps.toSet(), phone) { app, on ->
                        onUpdate.pc4 { it.copy(blockedApps = if (on) (it.blockedApps + app).distinct() else it.blockedApps - app) }
                    }
                }

                // ---- The safeguards: each session ----
                PolishGroup(stringResource(Res.string.pc4ui_section_session)) {
                    Column(Modifier.fillMaxWidth().padding(horizontal = PolishEdge, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        for (rule in listOf(Res.string.p6_pc4_rule_ask, Res.string.p6_pc4_rule_again, Res.string.p6_pc4_rule_lock)) Pc4Bullet(stringResource(rule))
                    }
                    Divider()
                    val labels = PhoneControl4Settings.SESSION_CHOICES.associateWith { stringResource(Res.string.pc4ui_minutes_value, it) }
                    Column(Modifier.fillMaxWidth().padding(horizontal = PolishEdge, vertical = 13.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(stringResource(Res.string.pc4ui_minutes), style = Theme[typography][body], color = Theme[colors][text])
                            Text(stringResource(Res.string.pc4ui_minutes_detail), style = Theme[typography][bodySmall], color = Theme[colors][textSecondary])
                        }
                        SegmentedControl(
                            options = PhoneControl4Settings.SESSION_CHOICES,
                            selected = own.minutes,
                            onSelect = { m -> onUpdate.pc4 { it.copy(sessionMinutes = m) } },
                            optionLabel = { labels.getValue(it) },
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                    Divider()
                    Pc4Switch(
                        title = stringResource(Res.string.pc4ui_screenshots),
                        detail = stringResource(Res.string.pc4ui_screenshots_detail),
                        risk = stringResource(Res.string.p6_pc4_risk_pictures),
                        checked = own.screenshots,
                        onCheckedChange = { on -> onUpdate.pc4 { it.copy(screenshots = on) } },
                    )
                }

                // ---- [52] Luna's control service, [92] Shizuku ----
                PolishGroup(stringResource(Res.string.pc4ui_section_ways)) {
                    // Which way a session would take now, once a switch is on: the service first, else Shizuku.
                    if (own.anyWay && phone != null) {
                        val serviceReady = own.accessibility && phone.serviceOn
                        val shizukuReady = own.shizuku && phone.shizuku == ShizukuState.Ready
                        when {
                            serviceReady -> Pc4Ready(stringResource(Res.string.p6_pc4_now_service), top = 14.dp)
                            shizukuReady -> Pc4Ready(stringResource(Res.string.p6_pc4_now_shizuku), top = 14.dp)
                            else -> Pc4Note(stringResource(Res.string.p6_pc4_now_none), needed = true, top = 14.dp)
                        }
                        Divider()
                    }
                    Pc4Switch(
                        title = stringResource(Res.string.pc4ui_service),
                        detail = stringResource(Res.string.pc4ui_service_detail),
                        checked = own.accessibility,
                        onCheckedChange = { on -> onUpdate.pc4 { it.copy(accessibility = on) } },
                    )
                    if (own.accessibility && phone != null) {
                        if (phone.serviceOn) {
                            Pc4Ready(stringResource(Res.string.pc4ui_service_ready))
                        } else {
                            Pc4Note(stringResource(Res.string.pc4ui_service_off), needed = true)
                            Pc4Action(stringResource(Res.string.pc4ui_service_open), Lucide.SlidersHorizontal, phone.openAccessibility)
                        }
                    }
                    Divider()
                    if (phone?.shizuku == ShizukuState.NotInBuild) {
                        Pc4Note(stringResource(Res.string.pc4ui_shizuku_none))
                    } else {
                        Pc4Switch(
                            title = stringResource(Res.string.pc4ui_shizuku),
                            detail = stringResource(Res.string.pc4ui_shizuku_detail),
                            risk = stringResource(Res.string.p6_pc4_risk_shell),
                            checked = own.shizuku,
                            onCheckedChange = { on ->
                                onUpdate.pc4 { it.copy(shizuku = on) }
                                // Shizuku's own prompt, only now that the user chose it.
                                if (on && phone?.shizuku == ShizukuState.NeedsPermission) phone.requestShizuku()
                            },
                        )
                        // What Shizuku's rights mean, in full, never folded away.
                        Pc4Note(stringResource(Res.string.pc4ui_shizuku_note), top = 0.dp)
                        if (own.shizuku && phone != null) {
                            when (phone.shizuku) {
                                ShizukuState.NotInstalled -> {
                                    Pc4Note(stringResource(Res.string.pc4ui_shizuku_missing), needed = true)
                                    Pc4Action(stringResource(Res.string.pc4ui_shizuku_get), Lucide.SquareTerminal, phone.openShizuku)
                                }
                                ShizukuState.NotRunning -> {
                                    Pc4Note(stringResource(Res.string.pc4ui_shizuku_stopped), needed = true)
                                    Pc4Action(stringResource(Res.string.pc4ui_shizuku_open), Lucide.SquareTerminal, phone.openShizuku)
                                }
                                ShizukuState.TooOld -> Pc4Note(stringResource(Res.string.pc4ui_shizuku_old), needed = true)
                                ShizukuState.NeedsPermission -> {
                                    Pc4Note(stringResource(Res.string.pc4ui_shizuku_ask), needed = true)
                                    Pc4Action(stringResource(Res.string.pc4ui_shizuku_allow), Lucide.ShieldCheck, phone.requestShizuku)
                                }
                                ShizukuState.Ready -> Pc4Ready(stringResource(Res.string.pc4ui_shizuku_ready))
                                ShizukuState.NotInBuild -> Unit
                            }
                        }
                    }
                }
                Text(
                    stringResource(Res.string.pc4ui_footer),
                    style = Theme[typography][bodySmall],
                    color = Theme[colors][textSecondary],
                    modifier = Modifier.padding(horizontal = PolishEdge),
                )
            }
        }
    }
}

/** What is always kept out, one per line so it can be scanned. */
private val Pc4AlwaysKeptOut = listOf(
    Res.string.p6_pc4_kept_luna, Res.string.p6_pc4_kept_shade, Res.string.p6_pc4_kept_prompts, Res.string.p6_pc4_kept_money,
    Res.string.p6_pc4_kept_passwords, Res.string.p6_pc4_kept_fields, Res.string.p6_pc4_kept_secure,
)

/** One item of a list: a small dot and the words, in the text colour. */
@Composable
private fun Pc4Bullet(said: String) {
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.Top) {
        Box(Modifier.padding(top = 7.dp).size(5.dp).background(Theme[colors][textSecondary], CircleShape))
        Text(said, style = Theme[typography][bodySmall], color = Theme[colors][text], modifier = Modifier.weight(1f))
    }
}

/**
 * A switch with its title, a [risk] mark under it when it reaches further (in the danger colour, apart from the setup
 * warnings' amber), and what it does. The switch sits level with the title, and the whole row toggles it.
 */
@Composable
private fun Pc4Switch(title: String, detail: String, checked: Boolean, onCheckedChange: (Boolean) -> Unit, risk: String? = null) {
    // Tells settings search its words, as the shared SwitchRow it replaced did, and hides when a search leaves it out.
    if (!settingRowShown(title, detail, risk)) return
    Row(
        Modifier
            .fillMaxWidth()
            .handCursor()
            .toggleable(value = checked, role = Role.Switch, onValueChange = onCheckedChange)
            .padding(horizontal = PolishEdge, vertical = 13.dp),
        horizontalArrangement = Arrangement.spacedBy(14.dp),
        verticalAlignment = Alignment.Top,
    ) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(title, style = Theme[typography][body], color = Theme[colors][text])
            if (risk != null) PolishRiskMark(risk)
            Text(detail, style = Theme[typography][bodySmall], color = Theme[colors][textSecondary])
        }
        Switch(checked)
    }
}

/** A line of explanation; [needed] when it says what's still missing (a switch on whose way isn't ready yet). */
@Composable
private fun Pc4Note(said: String, needed: Boolean = false, top: androidx.compose.ui.unit.Dp = 12.dp) {
    if (!needed) {
        Text(
            said,
            style = Theme[typography][bodySmall],
            color = Theme[colors][textSecondary],
            modifier = Modifier.fillMaxWidth().padding(start = PolishEdge, end = PolishEdge, top = top, bottom = 12.dp),
        )
        return
    }
    // Not only a colour: a warning sign beside it, so it reads as what's missing (and in the E Ink theme too).
    Box(Modifier.fillMaxWidth().padding(start = PolishEdge, end = PolishEdge, top = top, bottom = 12.dp)) {
        PolishLine(Lucide.TriangleAlert, said, Theme[colors][warning])
    }
}

/** A way that is ready: a tick and the words, in the success colour. */
@Composable
private fun Pc4Ready(said: String, top: androidx.compose.ui.unit.Dp = 0.dp) {
    Box(Modifier.fillMaxWidth().padding(start = PolishEdge, end = PolishEdge, top = top, bottom = 12.dp)) {
        PolishLine(Lucide.CircleCheck, said, Theme[colors][success])
    }
}

/** What fixes a missing step, as a button under its note, on the text's edge. */
@Composable
private fun Pc4Action(title: String, icon: ImageVector, onClick: () -> Unit) {
    Box(Modifier.fillMaxWidth().padding(start = PolishEdge, end = PolishEdge, bottom = 14.dp)) {
        Button(title, onClick = onClick, variant = ButtonVariant.Outline, size = ButtonSize.Medium, leadingIcon = icon)
    }
}

/** The apps the user keeps out, folded under a row that names them. */
@Composable
private fun Pc4AppPicker(chosen: Set<String>, phone: PhoneControl4PhoneState?, onToggle: (String, Boolean) -> Unit) {
    val title = stringResource(Res.string.pc4ui_apps_pick)
    if (!settingShown(title)) return
    var open by remember { mutableStateOf(false) }
    // The picked apps' names, read once for the row (package names until then).
    val names by produceState(emptyMap<String, String>(), chosen) {
        if (chosen.isNotEmpty()) value = runCatching { phone?.apps?.invoke()?.toMap() }.getOrNull().orEmpty()
    }
    val picked = chosen.map { names[it] ?: it }.sortedBy { it.lowercase() }
    Row(
        Modifier.fillMaxWidth().handCursor().clickable(role = Role.Button) { open = !open }.padding(horizontal = PolishEdge, vertical = 13.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(title, style = Theme[typography][body], color = Theme[colors][text])
            Text(
                if (picked.isEmpty()) stringResource(Res.string.p6_pc4_apps_none) else picked.joinToString(", "),
                style = Theme[typography][bodySmall],
                color = if (picked.isEmpty()) Theme[colors][textSecondary] else Theme[colors][text],
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
        UnstyledIcon(if (open) Lucide.ChevronUp else Lucide.ChevronDown, contentDescription = null, tint = Theme[colors][textSecondary], modifier = Modifier.size(18.dp))
    }
    if (!open) return
    val apps by produceState(chosen.map { it to it }, phone) { value = phone?.apps?.invoke()?.takeIf { it.isNotEmpty() } ?: chosen.map { it to it } }
    apps.sortedBy { (id, _) -> id !in chosen }.forEach { (id, label) ->
        Divider()
        SwitchRow(title = label, detail = null, checked = id in chosen, onCheckedChange = { on -> onToggle(id, on) })
    }
}

// ---- The tool on the Phone tools page (PhoneTools3Settings.kt calls these with one line each) ----

internal fun phoneControl4TitleRes(tool: PhoneTool): StringResource? = if (tool == PhoneTool.Control) Res.string.pc4ui_tool_title else null

internal fun phoneControl4DetailRes(tool: PhoneTool): StringResource? = if (tool == PhoneTool.Control) Res.string.pc4ui_tool_detail else null

internal fun phoneControl4Icon(tool: PhoneTool): ImageVector? = if (tool == PhoneTool.Control) Lucide.MousePointerClick else null

/** Under the tool's switch, once on: the way to the page where its reach is chosen. */
@Composable
internal fun PhoneControl4ToolRows(tool: PhoneTool) {
    if (tool != PhoneTool.Control) return
    Divider()
    ActionRow(stringResource(Res.string.pc4ui_tool_choose), Lucide.SlidersHorizontal) { PhoneControl4Nav.open = true }
}

/** What the tool still needs before the agent can use it, for the Phone tools page; null when a way is ready. */
internal fun phoneControl4Missing(tool: PhoneTool): StringResource? {
    if (tool != PhoneTool.Control) return null
    val device = phoneControl4Device() ?: return null
    val own = runCatching { org.koin.mp.KoinPlatform.getKoinOrNull()?.getOrNull<SettingsStore>()?.settings?.value?.phoneControl4 }.getOrNull()
        ?: PhoneControl4Settings()
    val ready = (own.accessibility && device.serviceOn()) || (own.shizuku && device.shizukuState() == ShizukuState.Ready)
    return if (ready) null else Res.string.pc4ui_need_way
}

package dev.hermeskotlin.ui.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.selection.toggleable
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.scale
import androidx.compose.ui.semantics.Role
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import com.composables.icons.lucide.ChevronRight
import com.composables.icons.lucide.Power
import com.composables.icons.lucide.TriangleAlert
import com.composeunstyled.UnstyledIcon
import dev.hermeskotlin.designsystem.*
import dev.hermeskotlin.designsystem.components.*
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.input.clearText
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import com.composables.icons.lucide.AudioLines
import com.composables.icons.lucide.Camera
import com.composables.icons.lucide.Layers
import com.composables.icons.lucide.Lock
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.MapPin
import com.composables.icons.lucide.Mic
import com.composables.icons.lucide.ShieldAlert
import com.composables.icons.lucide.ShieldCheck
import com.composables.icons.lucide.Share2
import com.composables.icons.lucide.Siren
import com.composables.icons.lucide.Trash2
import com.composeunstyled.Text
import com.composeunstyled.theme.Theme
import dev.hermeskotlin.core.phone.PhoneTool
import dev.hermeskotlin.core.phonetools4.AntiTheftState
import dev.hermeskotlin.core.phonetools4.AntiTheftStore
import dev.hermeskotlin.core.phonetools4.PhoneTools4Settings
import dev.hermeskotlin.core.phonetools4.THEFT_TOOLS
import dev.hermeskotlin.core.phonetools4.TheftEvent
import dev.hermeskotlin.core.settings.*
import dev.hermeskotlin.ui.PlatformBackHandler
import dev.hermeskotlin.ui.components.ScreenScaffold
import dev.hermeskotlin.ui.isDesktop
import dev.hermeskotlin.ui.resources.*
import kotlinx.coroutines.flow.MutableStateFlow
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.stringResource

/** Whether Settings › Phone › Anti-theft is open; the settings page draws it over itself. */
internal object AntiTheftNav {
    var open by mutableStateOf(false)
}

private fun (((AppSettings) -> AppSettings) -> Unit).pt4(change: (PhoneTools4Settings) -> PhoneTools4Settings) =
    this { it.copy(phoneTools4 = change(it.phoneTools4)) }

/** The row in Settings › Phone that opens the page. Phone only. */
@Composable
internal fun AntiTheftSettingsEntry(settings: AppSettings) {
    if (isDesktop) return
    Divider()
    NavRow(
        title = stringResource(Res.string.ptl4_at_title),
        detail = stringResource(if (settings.phoneTools4.theftArmed) Res.string.ptl4_at_entry_armed else Res.string.ptl4_at_entry_detail),
        icon = Lucide.ShieldAlert,
        onClick = { AntiTheftNav.open = true },
    )
}

/** The page, over the settings page while [AntiTheftNav.open]. */
@Composable
internal fun AntiTheftSettingsOverlay(settings: AppSettings, onUpdate: ((AppSettings) -> AppSettings) -> Unit, onOpenPhoneTools: (() -> Unit)? = null) {
    if (!AntiTheftNav.open || isDesktop) return
    PlatformBackHandler(enabled = true) { AntiTheftNav.open = false }
    val store = remember { runCatching { org.koin.mp.KoinPlatform.getKoinOrNull()?.getOrNull<AntiTheftStore>() }.getOrNull() }
    val state by (store?.value ?: remember { MutableStateFlow(AntiTheftState()) }).collectAsState()
    val phone = rememberAntiTheftPhone()
    var kept by remember { mutableStateOf(0) }
    val files by produceState(emptyList<TheftFile>(), phone, kept, state.events.size) { value = phone?.files().orEmpty() }
    AntiTheftSettingsView(
        settings, onUpdate, state, phone, files,
        onSetCode = { code -> store?.setCode(code) == true },
        onClearKept = {
            store?.clearKept()
            phone?.deleteAll()
            kept++
        },
        onBack = { AntiTheftNav.open = false },
        onOpenPhoneTools = onOpenPhoneTools,
    )
}

/**
 * Settings › Phone › Anti-theft (round 4, phonetools4 [R4-1-27]): what each anti-theft tool does, with whom, where what
 * it takes stays, and how to turn it off; the theft code and the arm switch; the tools' own switches; what Android
 * must allow; the SIM watch; and what's kept on the phone. Everything starts off. Stateless, so previews and snapshots
 * draw it ([phone] null draws no permission rows).
 */
@Composable
internal fun AntiTheftSettingsView(
    settings: AppSettings,
    onUpdate: ((AppSettings) -> AppSettings) -> Unit,
    state: AntiTheftState,
    phone: AntiTheftPhone?,
    files: List<TheftFile>,
    onSetCode: (String) -> Boolean,
    onClearKept: () -> Unit,
    onBack: () -> Unit,
    /** Opens Settings › Phone tools, where each tool's Ask first is; null draws no link. */
    onOpenPhoneTools: (() -> Unit)? = null,
) {
    val own = settings.phoneTools4
    val on = settings.phoneToolsOn.toSet()
    var deleting by remember { mutableStateOf(false) }
    // Deleting can't be undone: asked once more, with the destructive button.
    Dialog(
        visible = deleting,
        onDismissRequest = { deleting = false },
        title = stringResource(Res.string.ptl4_at_delete_title),
        message = stringResource(Res.string.ptl4_at_delete_message),
        actions = {
            Button(stringResource(Res.string.common_cancel), onClick = { deleting = false }, variant = ButtonVariant.Ghost, size = ButtonSize.Small)
            Button(stringResource(Res.string.ptl4_at_delete_confirm), onClick = {
                deleting = false
                onClearKept()
            }, variant = ButtonVariant.Danger, size = ButtonSize.Small)
        },
    )
    ScreenScaffold(title = stringResource(Res.string.ptl4_at_title), onBack = onBack, titleMaxLines = 2) {
        LunaSettingsLook(target = null) {
            Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(20.dp)) {
                // ---- Where it stands, and arming: the page's first and strongest control ----
                val armed = own.theftArmed && state.hasCode
                val toolsOn = THEFT_TOOLS.count { it.id in on }
                AtArmCard(armed, toolsOn, state.hasCode, enabled = state.hasCode || own.theftArmed) { arm -> onUpdate.pt4 { it.copy(theftArmed = arm) } }

                Surface(Modifier.fillMaxWidth()) { AtNote(stringResource(Res.string.ptl4_at_note)) }

                // ---- The theft code ----
                LunaGroup(null) {
                    CodeField(state.hasCode, onSetCode)
                }

                // ---- The tools, each on its own switch, said in full ----
                PolishGroup(stringResource(Res.string.ptl4_at_section_tools)) {
                    if (!settings.phoneTools) {
                        AtNote(stringResource(Res.string.ptl4_at_tools_master_off))
                        Divider()
                    }
                    THEFT_TOOLS.forEachIndexed { i, tool ->
                        if (i > 0) Divider()
                        PolishSwitch(
                            title = stringResource(theftTitle(tool)),
                            detail = stringResource(theftDetail(tool)),
                            risk = theftRisk(tool)?.let { stringResource(it) },
                            checked = tool.id in on,
                            onCheckedChange = { turnOn ->
                                onUpdate { s -> s.copy(phoneToolsOn = if (turnOn) (s.phoneToolsOn + tool.id).distinct() else s.phoneToolsOn - tool.id) }
                                if (turnOn && phone != null) theftNeeds(tool).firstOrNull(phone::missing)?.let(phone::request)
                            },
                        )
                    }
                }
                // Ask first is a safeguard this asks the owner to switch off: framed as the warning it is.
                AtAskFirstCard(onOpenPhoneTools)

                // ---- What Android must allow, for the tools that are on ----
                val needs = THEFT_TOOLS.filter { it.id in on }.flatMap(::theftNeeds).distinct() +
                    if (own.theftSimWatch) listOf(AntiTheftNeed.PhoneState) else emptyList()
                val missing = phone?.let { p -> needs.distinct().filter(p::missing) }.orEmpty()
                if (missing.isNotEmpty() && phone != null) {
                    PolishGroup(stringResource(Res.string.ptl4_at_section_allow)) {
                        missing.forEachIndexed { i, need ->
                            if (i > 0) Divider()
                            ActionRow(stringResource(needLabel(need)), Lucide.ShieldCheck) { phone.request(need) }
                        }
                    }
                }

                // ---- SIM watch and choices ----
                PolishGroup(stringResource(Res.string.ptl4_at_section_more)) {
                    PolishSwitch(
                        title = stringResource(Res.string.ptl4_at_sim),
                        detail = stringResource(Res.string.ptl4_at_sim_detail),
                        checked = own.theftSimWatch,
                        onCheckedChange = { watch ->
                            onUpdate.pt4 { it.copy(theftSimWatch = watch) }
                            if (watch && phone?.missing(AntiTheftNeed.PhoneState) == true) phone.request(AntiTheftNeed.PhoneState)
                        },
                    )
                    Divider()
                    AtChoice(stringResource(Res.string.ptl4_at_audio_len), stringResource(Res.string.ptl4_at_audio_len_detail)) {
                        val labels = PhoneTools4Settings.AUDIO_CHOICES.associateWith { stringResource(Res.string.ptl4_at_seconds, it) }
                        SegmentedControl(
                            options = PhoneTools4Settings.AUDIO_CHOICES,
                            selected = own.theftAudioSeconds,
                            onSelect = { n -> onUpdate.pt4 { it.copy(theftAudioSeconds = n) } },
                            optionLabel = { labels.getValue(it) },
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                    Divider()
                    AtChoice(stringResource(Res.string.ptl4_at_trail_every), stringResource(Res.string.ptl4_at_trail_every_detail)) {
                        PolishLine(Lucide.MapPin, stringResource(Res.string.p6_at_trail_always), Theme[colors][text])
                        val labels = PhoneTools4Settings.TRAIL_CHOICES.associateWith { stringResource(Res.string.ptl4_at_minutes, it) }
                        SegmentedControl(
                            options = PhoneTools4Settings.TRAIL_CHOICES,
                            selected = own.theftTrailMinutes,
                            onSelect = { n -> onUpdate.pt4 { it.copy(theftTrailMinutes = n) } },
                            optionLabel = { labels.getValue(it) },
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                }

                // ---- Kept on this phone ----
                PolishGroup(stringResource(Res.string.ptl4_at_section_kept)) {
                    val photos = files.count { it.photo }
                    val clips = files.size - photos
                    val sims = state.events.count { it.kind == TheftEvent.Kind.SimChanged }
                    AtNote(stringResource(Res.string.ptl4_at_kept_counts, photos, clips, state.trail.size, sims))
                    files.take(MAX_FILES_SHOWN).forEach { file ->
                        Divider()
                        FileRow(file, onShare = phone?.let { p -> { p.share(file.name) } })
                    }
                    if (files.isNotEmpty() || state.trail.isNotEmpty() || state.events.isNotEmpty()) {
                        Divider()
                        Box(Modifier.fillMaxWidth().padding(horizontal = PolishEdge, vertical = 14.dp)) {
                            Button(stringResource(Res.string.ptl4_at_delete_kept), onClick = { deleting = true }, variant = ButtonVariant.Danger, leadingIcon = Lucide.Trash2)
                        }
                    }
                }
                Text(
                    stringResource(Res.string.ptl4_at_footer),
                    style = Theme[typography][bodySmall],
                    color = Theme[colors][textSecondary],
                    modifier = Modifier.padding(horizontal = PolishEdge),
                )
            }
        }
    }
}

private const val MAX_FILES_SHOWN = 10

/** Set or change the theft code: typed hidden, saved with Save, never shown again. */
@Composable
private fun CodeField(hasCode: Boolean, onSetCode: (String) -> Boolean) {
    val title = stringResource(Res.string.ptl4_at_code)
    if (!settingShown(title)) return
    val field = rememberTextFieldState()
    var tooShort by remember { mutableStateOf(false) }
    var saved by remember { mutableStateOf(false) }
    LaunchedEffect(field.text) { if (field.text.isNotEmpty()) saved = false }
    Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(title, style = Theme[typography][body], color = Theme[colors][text])
        Text(
            stringResource(if (hasCode) Res.string.ptl4_at_code_set else Res.string.ptl4_at_code_detail, AntiTheftStore.MIN_CODE),
            style = Theme[typography][bodySmall],
            color = Theme[colors][textSecondary],
        )
        TextField(
            field, Modifier.fillMaxWidth(), password = true,
            placeholder = stringResource(if (hasCode) Res.string.ptl4_at_code_change else Res.string.ptl4_at_code_hint),
            error = if (tooShort) stringResource(Res.string.ptl4_at_code_short, AntiTheftStore.MIN_CODE) else null,
            supportingText = if (saved) stringResource(Res.string.ptl4_at_code_saved) else null,
        )
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
            Button(stringResource(Res.string.ptl4_at_code_save), onClick = {
                val ok = onSetCode(field.text.toString())
                tooShort = !ok
                if (ok) {
                    field.clearText()
                    saved = true
                }
            }, size = ButtonSize.Small, enabled = field.text.isNotEmpty())
        }
    }
}

@Composable
private fun FileRow(file: TheftFile, onShare: (() -> Unit)?) {
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        IconTile(if (file.photo) Lucide.Camera else Lucide.AudioLines)
        Column(Modifier.weight(1f)) {
            val kind = when {
                !file.photo -> Res.string.ptl4_at_file_audio
                file.name.endsWith("-front.jpg") -> Res.string.ptl4_at_file_front
                else -> Res.string.ptl4_at_file_back
            }
            Text(stringResource(kind), style = Theme[typography][body], color = Theme[colors][text])
            Text(
                stringResource(Res.string.ptl4_at_file_size, file.label, ((file.sizeBytes + 1023) / 1024).toInt()),
                style = Theme[typography][bodySmall],
                color = Theme[colors][textSecondary],
            )
        }
        if (onShare != null) {
            Button(stringResource(Res.string.ptl4_at_share), onClick = onShare, variant = ButtonVariant.Ghost, size = ButtonSize.Small, leadingIcon = Lucide.Share2)
        }
    }
}

@Composable
private fun AtNote(said: String) {
    Text(
        said,
        style = Theme[typography][bodySmall],
        color = Theme[colors][textSecondary],
        modifier = Modifier.fillMaxWidth().padding(horizontal = PolishEdge, vertical = 12.dp),
    )
}

/**
 * Whether anti-theft is armed and how many tools are on, over its Arm switch, and how to disarm beside it. Framed in
 * the accent while armed, so the page's state and its one deciding control are the first thing read.
 */
@Composable
private fun AtArmCard(armed: Boolean, toolsOn: Int, hasCode: Boolean, enabled: Boolean, onArm: (Boolean) -> Unit) {
    val title = stringResource(Res.string.ptl4_at_arm)
    val shape = RoundedCornerShape(Theme[radii][radiusLarge])
    Surface(
        Modifier.fillMaxWidth()
            .then(if (armed) Modifier.background(Theme[colors][accentSoft], shape).border(1.5.dp, Theme[colors][accent], shape) else Modifier.border(1.dp, Theme[colors][strokeStrong], shape)),
    ) {
        Column(Modifier.fillMaxWidth().padding(horizontal = PolishEdge, vertical = 16.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                TintedIcon(if (armed) Lucide.ShieldCheck else Lucide.ShieldAlert, if (armed) Theme[colors][accentText] else Theme[colors][textSecondary], size = TintedIconSize.Row)
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        stringResource(if (armed) Res.string.p6_at_armed else Res.string.p6_at_not_armed),
                        style = Theme[typography][body].copy(fontWeight = FontWeight.SemiBold, fontSize = 24.sp, lineHeight = 30.sp),
                        color = Theme[colors][text],
                    )
                    Text(stringResource(Res.string.p6_at_tools_on, toolsOn, THEFT_TOOLS.size), style = Theme[typography][body], color = Theme[colors][textSecondary])
                }
            }
            // The page's deciding control: its own row, the switch a size up, how to disarm right under its name.
            Row(
                Modifier.fillMaxWidth()
                    .lunaSettingTarget(title)
                    .handCursor(enabled)
                    .alpha(if (enabled) 1f else 0.5f)
                    .toggleable(value = armed, enabled = enabled, role = Role.Switch, onValueChange = onArm),
                horizontalArrangement = Arrangement.spacedBy(14.dp),
                verticalAlignment = Alignment.Top,
            ) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(title, style = Theme[typography][body].copy(fontWeight = FontWeight.SemiBold), color = Theme[colors][text])
                    if (hasCode) PolishLine(Lucide.Power, stringResource(Res.string.p6_at_disarm), Theme[colors][text])
                    Text(
                        stringResource(if (hasCode) Res.string.ptl4_at_arm_detail else Res.string.ptl4_at_arm_needs_code),
                        style = Theme[typography][bodySmall],
                        color = Theme[colors][textSecondary],
                    )
                }
                Box(Modifier.padding(top = 2.dp, end = 4.dp).scale(1.2f)) { Switch(armed) }
            }
        }
    }
}

/** A choice's title and what it sets, in full, over its control. */
@Composable
private fun AtChoice(title: String, detail: String, content: @Composable () -> Unit) {
    if (!settingRowShown(title, detail)) return
    Column(Modifier.fillMaxWidth().lunaSettingTarget(title).padding(horizontal = PolishEdge, vertical = 13.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(title, style = Theme[typography][body], color = Theme[colors][text])
            Text(detail, style = Theme[typography][bodySmall], color = Theme[colors][textSecondary])
        }
        content()
    }
}

/** The note that asks the owner to turn a safeguard off, as a framed warning with the way to that setting. */
@Composable
private fun AtAskFirstCard(onOpenPhoneTools: (() -> Unit)?) {
    val shape = RoundedCornerShape(Theme[radii][radiusLarge])
    Column(
        Modifier.fillMaxWidth().background(Theme[colors][warningSoft], shape).border(1.dp, Theme[colors][warning].fade(0.55f), shape)
            .padding(horizontal = PolishEdge, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            UnstyledIcon(Lucide.TriangleAlert, contentDescription = null, tint = Theme[colors][warning], modifier = Modifier.size(16.dp))
            Text(stringResource(Res.string.p6_at_ask_title), style = Theme[typography][body].copy(fontWeight = FontWeight.SemiBold), color = Theme[colors][text])
        }
        Text(stringResource(Res.string.ptl4_at_ask_note), style = Theme[typography][bodySmall], color = Theme[colors][text])
        if (onOpenPhoneTools != null) {
            Button(stringResource(Res.string.p6_at_ask_open), onClick = onOpenPhoneTools, variant = ButtonVariant.Outline, trailingIcon = Lucide.ChevronRight)
        }
    }
}

/** The mark a riskier tool carries: it records, follows, or does several things at once. */
private fun theftRisk(tool: PhoneTool): StringResource? = when (tool) {
    PhoneTool.TheftAudio -> Res.string.p6_at_risk_audio
    PhoneTool.TheftLocation -> Res.string.p6_at_risk_trail
    PhoneTool.TheftResponse -> Res.string.p6_at_risk_response
    else -> null
}

/** What Android must allow for [tool]. */
internal fun theftNeeds(tool: PhoneTool): List<AntiTheftNeed> = when (tool) {
    PhoneTool.TheftPhotos -> listOf(AntiTheftNeed.Camera, AntiTheftNeed.Overlay)
    PhoneTool.TheftAudio -> listOf(AntiTheftNeed.Microphone, AntiTheftNeed.Overlay)
    PhoneTool.TheftLocation -> listOf(AntiTheftNeed.Location, AntiTheftNeed.BackgroundLocation)
    PhoneTool.TheftLock -> listOf(AntiTheftNeed.DeviceAdmin)
    PhoneTool.TheftResponse -> emptyList()
    else -> emptyList()
}

private fun needLabel(need: AntiTheftNeed): StringResource = when (need) {
    AntiTheftNeed.Camera -> Res.string.ptl4_at_allow_camera
    AntiTheftNeed.Microphone -> Res.string.ptl4_at_allow_mic
    AntiTheftNeed.Location -> Res.string.ptl4_at_allow_location
    AntiTheftNeed.BackgroundLocation -> Res.string.ptl4_at_allow_location_always
    AntiTheftNeed.Overlay -> Res.string.ptl4_at_allow_overlay
    AntiTheftNeed.DeviceAdmin -> Res.string.ptl4_at_allow_admin
    AntiTheftNeed.PhoneState -> Res.string.ptl4_at_allow_phone_state
}

internal fun theftTitle(tool: PhoneTool): StringResource = when (tool) {
    PhoneTool.TheftPhotos -> Res.string.ptl4_tool_theft_photos
    PhoneTool.TheftLocation -> Res.string.ptl4_tool_theft_location
    PhoneTool.TheftAudio -> Res.string.ptl4_tool_theft_audio
    PhoneTool.TheftLock -> Res.string.ptl4_tool_theft_lock
    else -> Res.string.ptl4_tool_theft_response
}

internal fun theftDetail(tool: PhoneTool): StringResource = when (tool) {
    PhoneTool.TheftPhotos -> Res.string.ptl4_tool_theft_photos_detail
    PhoneTool.TheftLocation -> Res.string.ptl4_tool_theft_location_detail
    PhoneTool.TheftAudio -> Res.string.ptl4_tool_theft_audio_detail
    PhoneTool.TheftLock -> Res.string.ptl4_tool_theft_lock_detail
    else -> Res.string.ptl4_tool_theft_response_detail
}

internal fun theftIcon(tool: PhoneTool): ImageVector = when (tool) {
    PhoneTool.TheftPhotos -> Lucide.Camera
    PhoneTool.TheftLocation -> Lucide.MapPin
    PhoneTool.TheftAudio -> Lucide.Mic
    PhoneTool.TheftLock -> Lucide.Lock
    else -> Lucide.Siren
}

/** Under an anti-theft tool's switch on the Phone tools page: the way to this page. */
@Composable
internal fun AntiTheftToolRows(tool: PhoneTool) {
    if (tool !in THEFT_TOOLS) return
    Divider()
    ActionRow(stringResource(Res.string.ptl4_at_open), Lucide.Layers) { AntiTheftNav.open = true }
}

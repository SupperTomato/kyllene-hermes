package dev.hermeskotlin.ui.settings

import androidx.compose.foundation.layout.Arrangement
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
import com.composables.icons.lucide.SmartphoneNfc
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
import dev.hermeskotlin.designsystem.*
import dev.hermeskotlin.designsystem.components.*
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
internal fun AntiTheftSettingsOverlay(settings: AppSettings, onUpdate: ((AppSettings) -> AppSettings) -> Unit) {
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
                Surface(Modifier.fillMaxWidth()) { AtNote(stringResource(Res.string.ptl4_at_note)) }

                // ---- The theft code and arming ----
                LunaGroup(stringResource(Res.string.ptl4_at_section_arm)) {
                    CodeField(state.hasCode, onSetCode)
                    Divider()
                    SwitchRow(
                        title = stringResource(Res.string.ptl4_at_arm),
                        detail = stringResource(if (state.hasCode) Res.string.ptl4_at_arm_detail else Res.string.ptl4_at_arm_needs_code),
                        checked = own.theftArmed && state.hasCode,
                        enabled = state.hasCode || own.theftArmed,
                        onCheckedChange = { armed -> onUpdate.pt4 { it.copy(theftArmed = armed) } },
                        icon = Lucide.ShieldCheck,
                    )
                }

                // ---- The tools, each on its own switch ----
                LunaGroup(stringResource(Res.string.ptl4_at_section_tools)) {
                    if (!settings.phoneTools) {
                        AtNote(stringResource(Res.string.ptl4_at_tools_master_off))
                        Divider()
                    }
                    THEFT_TOOLS.forEachIndexed { i, tool ->
                        if (i > 0) Divider()
                        SwitchRow(
                            title = stringResource(theftTitle(tool)),
                            detail = stringResource(theftDetail(tool)),
                            checked = tool.id in on,
                            onCheckedChange = { turnOn ->
                                onUpdate { s -> s.copy(phoneToolsOn = if (turnOn) (s.phoneToolsOn + tool.id).distinct() else s.phoneToolsOn - tool.id) }
                                if (turnOn && phone != null) theftNeeds(tool).firstOrNull(phone::missing)?.let(phone::request)
                            },
                            icon = theftIcon(tool),
                        )
                    }
                    Divider()
                    AtNote(stringResource(Res.string.ptl4_at_ask_note))
                }

                // ---- What Android must allow, for the tools that are on ----
                val needs = THEFT_TOOLS.filter { it.id in on }.flatMap(::theftNeeds).distinct() +
                    if (own.theftSimWatch) listOf(AntiTheftNeed.PhoneState) else emptyList()
                val missing = phone?.let { p -> needs.distinct().filter(p::missing) }.orEmpty()
                if (missing.isNotEmpty() && phone != null) {
                    LunaGroup(stringResource(Res.string.ptl4_at_section_allow)) {
                        missing.forEachIndexed { i, need ->
                            if (i > 0) Divider()
                            ActionRow(stringResource(needLabel(need)), Lucide.ShieldCheck) { phone.request(need) }
                        }
                    }
                }

                // ---- SIM watch and choices ----
                LunaGroup(stringResource(Res.string.ptl4_at_section_more)) {
                    SwitchRow(
                        title = stringResource(Res.string.ptl4_at_sim),
                        detail = stringResource(Res.string.ptl4_at_sim_detail),
                        checked = own.theftSimWatch,
                        onCheckedChange = { watch ->
                            onUpdate.pt4 { it.copy(theftSimWatch = watch) }
                            if (watch && phone?.missing(AntiTheftNeed.PhoneState) == true) phone.request(AntiTheftNeed.PhoneState)
                        },
                        icon = Lucide.SmartphoneNfc,
                    )
                    Divider()
                    Field(stringResource(Res.string.ptl4_at_audio_len), stringResource(Res.string.ptl4_at_audio_len_detail)) {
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
                    Field(stringResource(Res.string.ptl4_at_trail_every), stringResource(Res.string.ptl4_at_trail_every_detail)) {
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
                LunaGroup(stringResource(Res.string.ptl4_at_section_kept)) {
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
                        ActionRow(stringResource(Res.string.ptl4_at_delete_kept), Lucide.Trash2) { deleting = true }
                    }
                }
                Text(
                    stringResource(Res.string.ptl4_at_footer),
                    style = Theme[typography][bodySmall],
                    color = Theme[colors][textTertiary],
                    modifier = Modifier.padding(horizontal = 6.dp),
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
            color = Theme[colors][textTertiary],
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
                color = Theme[colors][textTertiary],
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
        modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 12.dp),
    )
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

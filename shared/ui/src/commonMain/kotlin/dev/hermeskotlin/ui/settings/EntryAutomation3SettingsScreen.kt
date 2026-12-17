package dev.hermeskotlin.ui.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.composables.icons.lucide.BatteryCharging
import com.composables.icons.lucide.Bluetooth
import com.composables.icons.lucide.CalendarCheck
import com.composables.icons.lucide.Camera
import com.composables.icons.lucide.Hand
import com.composables.icons.lucide.Layers
import com.composables.icons.lucide.LayoutGrid
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.MessageSquareShare
import com.composables.icons.lucide.PictureInPicture2
import com.composables.icons.lucide.ScanText
import com.composables.icons.lucide.Share2
import com.composables.icons.lucide.ShieldCheck
import com.composables.icons.lucide.SlidersHorizontal
import com.composables.icons.lucide.Sparkles
import com.composables.icons.lucide.Volume2
import com.composables.icons.lucide.Workflow
import com.composables.icons.lucide.Zap
import com.composeunstyled.Text
import com.composeunstyled.theme.Theme
import dev.hermeskotlin.core.entry3.Entry3AgentSettings
import dev.hermeskotlin.core.entry3.Entry3TriggerPrompts
import dev.hermeskotlin.core.phone.clockTime
import dev.hermeskotlin.core.settings.AppSettings
import dev.hermeskotlin.core.settings.EntryAutomation3CarAction
import dev.hermeskotlin.core.settings.EntryAutomation3Settings
import dev.hermeskotlin.designsystem.*
import dev.hermeskotlin.designsystem.components.*
import dev.hermeskotlin.ui.PlatformBackHandler
import dev.hermeskotlin.ui.entry3.Entry3Phone
import dev.hermeskotlin.ui.entry3.rememberEntry3Phone
import dev.hermeskotlin.ui.isDesktop
import dev.hermeskotlin.ui.resources.*
import dev.hermeskotlin.ui.sessions.SubpageHeader
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import org.jetbrains.compose.resources.stringResource

/** Whether Settings › Phone › Triggers and shortcuts is open; the settings page draws it over itself. */
internal object EntryAutomation3Nav {
    var open by mutableStateOf(false)
}

/** The row in Settings › Phone that opens [EntryAutomation3SettingsView]. Phone only. */
@Composable
internal fun EntryAutomation3SettingsEntry(settings: AppSettings) {
    if (isDesktop) return
    val own = settings.entryAutomation3
    val on = listOf(own.chargingTrigger, own.carTrigger, own.meetingTrigger, own.taskerEvents, own.agentSettings, own.floatingChat, own.chatShortcuts).count { it }
    Divider()
    NavRow(
        title = stringResource(Res.string.ea3_title),
        detail = if (on == 0) stringResource(Res.string.ea3_entry_detail) else stringResource(Res.string.ea3_entry_detail_on, on),
        icon = Lucide.Zap,
        onClick = { EntryAutomation3Nav.open = true },
    )
}

/** The page, over the settings page while [EntryAutomation3Nav.open]. */
@Composable
internal fun EntryAutomation3SettingsOverlay(settings: AppSettings, onUpdate: ((AppSettings) -> AppSettings) -> Unit) {
    if (!EntryAutomation3Nav.open || isDesktop) return
    PlatformBackHandler(enabled = true) { EntryAutomation3Nav.open = false }
    EntryAutomation3SettingsView(settings, onUpdate, phone = rememberEntry3Phone(), onBack = { EntryAutomation3Nav.open = false })
}

private fun (((AppSettings) -> AppSettings) -> Unit).ea3(change: (EntryAutomation3Settings) -> EntryAutomation3Settings) =
    this { it.copy(entryAutomation3 = change(it.entryAutomation3)) }

/**
 * Settings › Phone › Triggers and shortcuts: context triggers, the share sheet's actions, launcher shortcuts and widget
 * buttons, the assistant's gestures and screen privacy, a chat over other apps, Tasker events and the settings Hermes
 * may change. Stateless but for its dialogs, so previews can draw it ([phone] null draws no permission rows).
 */
@Composable
internal fun EntryAutomation3SettingsView(
    settings: AppSettings,
    onUpdate: ((AppSettings) -> AppSettings) -> Unit,
    phone: Entry3Phone?,
    onBack: () -> Unit,
) {
    val own = settings.entryAutomation3
    var picking by remember { mutableStateOf<Boolean?>(null) }
    QuietTimeDialog(start = picking, from = own.chargingFrom, until = own.chargingUntil, onDismiss = { picking = null }) { start, minute ->
        onUpdate.ea3 { if (start) it.copy(chargingFrom = minute) else it.copy(chargingUntil = minute) }
        picking = null
    }
    Box(
        Modifier.fillMaxSize().background(Theme[colors][background]).halo().windowInsetsPadding(WindowInsets.safeDrawing),
        contentAlignment = Alignment.TopCenter,
    ) {
        Column(Modifier.widthIn(max = 640.dp).fillMaxSize()) {
            SubpageHeader(stringResource(Res.string.ea3_title), onBack = onBack)
            Column(
                Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(start = 14.dp, end = 14.dp, bottom = 32.dp),
                verticalArrangement = Arrangement.spacedBy(22.dp),
            ) {
                Section(stringResource(Res.string.ea3_section_triggers)) {
                    Note(stringResource(Res.string.ea3_triggers_note))
                    Entry3ChargingRows(own, onUpdate) { picking = it }
                    Entry3CarRows(own, onUpdate, phone)
                    Entry3MeetingRows(own, onUpdate, phone)
                    Divider()
                    Field(stringResource(Res.string.ea3_cooldown), detail = stringResource(Res.string.ea3_cooldown_detail)) {
                        SegmentedControl(
                            options = COOLDOWNS,
                            selected = COOLDOWNS.minByOrNull { kotlin.math.abs(it - own.triggerCooldownMinutes) } ?: 30,
                            onSelect = { m -> onUpdate.ea3 { it.copy(triggerCooldownMinutes = m) } },
                            optionLabel = { "$it min" },
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                    Divider()
                    SwitchRow(
                        title = stringResource(Res.string.ea3_read_aloud),
                        detail = stringResource(Res.string.ea3_read_aloud_detail),
                        checked = own.triggerReadAloud,
                        onCheckedChange = { on -> onUpdate.ea3 { it.copy(triggerReadAloud = on) } },
                        icon = Lucide.Volume2,
                    )
                }

                Section(stringResource(Res.string.ea3_section_share)) {
                    SwitchRow(
                        title = stringResource(Res.string.ea3_share_actions),
                        detail = stringResource(Res.string.ea3_share_actions_detail),
                        checked = own.shareQuickActions,
                        onCheckedChange = { on -> onUpdate.ea3 { it.copy(shareQuickActions = on) } },
                        icon = Lucide.Share2,
                    )
                    Divider()
                    SwitchRow(
                        title = stringResource(Res.string.ea3_capture_shortcuts),
                        detail = stringResource(Res.string.ea3_capture_shortcuts_detail),
                        checked = own.captureShortcuts,
                        onCheckedChange = { on -> onUpdate.ea3 { it.copy(captureShortcuts = on) } },
                        icon = Lucide.Sparkles,
                    )
                    Divider()
                    SwitchRow(
                        title = stringResource(Res.string.ea3_chat_shortcuts),
                        detail = stringResource(Res.string.ea3_chat_shortcuts_detail),
                        checked = own.chatShortcuts,
                        onCheckedChange = { on -> onUpdate.ea3 { it.copy(chatShortcuts = on) } },
                        icon = Lucide.MessageSquareShare,
                    )
                    Divider()
                    SwitchRow(
                        title = stringResource(Res.string.ea3_widget_camera),
                        detail = stringResource(Res.string.ea3_widget_camera_detail),
                        checked = own.widgetCameraPhotos,
                        onCheckedChange = { on -> onUpdate.ea3 { it.copy(widgetCameraPhotos = on) } },
                        icon = Lucide.Camera,
                    )
                    Divider()
                    Field(stringResource(Res.string.ea3_bot_widget), detail = stringResource(Res.string.ea3_bot_widget_detail)) {
                        SegmentedControl(
                            options = WIDGET_MINUTES,
                            selected = WIDGET_MINUTES.minByOrNull { kotlin.math.abs(it - own.botWidgetMinutes) } ?: 30,
                            onSelect = { m -> onUpdate.ea3 { it.copy(botWidgetMinutes = m) } },
                            optionLabel = { "$it min" },
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                }

                Section(stringResource(Res.string.ea3_section_assistant)) {
                    SwitchRow(
                        title = stringResource(Res.string.ea3_gestures),
                        detail = stringResource(Res.string.ea3_gestures_detail),
                        checked = own.assistantGestures,
                        onCheckedChange = { on -> onUpdate.ea3 { it.copy(assistantGestures = on) } },
                        icon = Lucide.Hand,
                    )
                    if (own.assistantGestures) {
                        Divider()
                        SwitchRow(
                            title = stringResource(Res.string.ea3_side_key_screen),
                            detail = stringResource(Res.string.ea3_side_key_screen_detail),
                            checked = own.sideKeyScreen,
                            onCheckedChange = { on -> onUpdate.ea3 { it.copy(sideKeyScreen = on) } },
                        )
                    }
                    Divider()
                    SwitchRow(
                        title = stringResource(Res.string.ea3_panel_chips),
                        detail = stringResource(Res.string.ea3_panel_chips_detail),
                        checked = own.panelChips,
                        onCheckedChange = { on -> onUpdate.ea3 { it.copy(panelChips = on) } },
                        icon = Lucide.Sparkles,
                    )
                    Divider()
                    SwitchRow(
                        title = stringResource(Res.string.ea3_screen_privacy),
                        detail = stringResource(Res.string.ea3_screen_privacy_detail),
                        checked = own.screenPrivacy,
                        onCheckedChange = { on -> onUpdate.ea3 { it.copy(screenPrivacy = on) } },
                        icon = Lucide.ShieldCheck,
                    )
                    Divider()
                    SwitchRow(
                        title = stringResource(Res.string.ea3_reader),
                        detail = stringResource(Res.string.ea3_reader_detail),
                        checked = own.screenReadFallback,
                        onCheckedChange = { on -> onUpdate.ea3 { it.copy(screenReadFallback = on) } },
                        icon = Lucide.ScanText,
                    )
                    if (own.screenReadFallback && phone != null && !phone.readerOn) {
                        Divider()
                        ActionRow(stringResource(Res.string.ea3_reader_open), Lucide.SlidersHorizontal, phone::openAccessibilitySettings)
                    }
                }

                Section(stringResource(Res.string.ea3_section_over_apps)) {
                    SwitchRow(
                        title = stringResource(Res.string.ea3_pip),
                        detail = stringResource(Res.string.ea3_pip_detail),
                        checked = own.pipChat,
                        onCheckedChange = { on -> onUpdate.ea3 { it.copy(pipChat = on, pipOnLeave = on && it.pipOnLeave) } },
                        icon = Lucide.PictureInPicture2,
                    )
                    if (own.pipChat) {
                        Divider()
                        SwitchRow(
                            title = stringResource(Res.string.ea3_pip_leave),
                            detail = stringResource(Res.string.ea3_pip_leave_detail),
                            checked = own.pipOnLeave,
                            onCheckedChange = { on -> onUpdate.ea3 { it.copy(pipOnLeave = on) } },
                        )
                    }
                    Divider()
                    SwitchRow(
                        title = stringResource(Res.string.ea3_floating),
                        detail = stringResource(Res.string.ea3_floating_detail),
                        checked = own.floatingChat,
                        onCheckedChange = { on ->
                            onUpdate.ea3 { it.copy(floatingChat = on) }
                            // Asked for only when it's turned on.
                            if (on && phone != null && !phone.overlayAllowed) phone.openOverlaySettings()
                        },
                        icon = Lucide.Layers,
                    )
                    if (own.floatingChat && phone != null && !phone.overlayAllowed) {
                        Divider()
                        ActionRow(stringResource(Res.string.ea3_overlay_allow), Lucide.SlidersHorizontal, phone::openOverlaySettings)
                    }
                }

                Section(stringResource(Res.string.ea3_section_tasker)) {
                    SwitchRow(
                        title = stringResource(Res.string.ea3_tasker_events),
                        detail = stringResource(Res.string.ea3_tasker_events_detail),
                        checked = own.taskerEvents,
                        onCheckedChange = { on -> onUpdate.ea3 { it.copy(taskerEvents = on, taskerEventText = on && it.taskerEventText) } },
                        icon = Lucide.Workflow,
                    )
                    if (own.taskerEvents) {
                        Divider()
                        SwitchRow(
                            title = stringResource(Res.string.ea3_tasker_text),
                            detail = stringResource(Res.string.ea3_tasker_text_detail),
                            checked = own.taskerEventText,
                            onCheckedChange = { on -> onUpdate.ea3 { it.copy(taskerEventText = on) } },
                        )
                    }
                }

                Section(stringResource(Res.string.ea3_section_agent)) {
                    SwitchRow(
                        title = stringResource(Res.string.ea3_agent_settings),
                        detail = stringResource(Res.string.ea3_agent_settings_detail),
                        checked = own.agentSettings,
                        onCheckedChange = { on -> onUpdate.ea3 { it.copy(agentSettings = on) } },
                        icon = Lucide.LayoutGrid,
                    )
                    if (own.agentSettings) {
                        Note(stringResource(Res.string.ea3_agent_settings_pick))
                        Entry3AgentSettings.ALL.forEach { shared ->
                            Divider()
                            SwitchRow(
                                title = shared.title,
                                detail = shared.section,
                                checked = shared.key in own.agentSettingsKeys,
                                onCheckedChange = { on ->
                                    onUpdate.ea3 { it.copy(agentSettingsKeys = if (on) (it.agentSettingsKeys + shared.key).distinct() else it.agentSettingsKeys - shared.key) }
                                },
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun Note(text: String) {
    Text(text, style = Theme[typography][bodySmall], color = Theme[colors][textTertiary], modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp))
}

@Composable
private fun Entry3ChargingRows(own: EntryAutomation3Settings, onUpdate: ((AppSettings) -> AppSettings) -> Unit, onPick: (Boolean) -> Unit) {
    Divider()
    SwitchRow(
        title = stringResource(Res.string.ea3_charging),
        detail = stringResource(Res.string.ea3_charging_detail),
        checked = own.chargingTrigger,
        onCheckedChange = { on -> onUpdate.ea3 { it.copy(chargingTrigger = on) } },
        icon = Lucide.BatteryCharging,
    )
    if (!own.chargingTrigger) return
    Divider()
    TimeRow(stringResource(Res.string.ea3_charging_from), own.chargingFrom) { onPick(true) }
    Divider()
    TimeRow(stringResource(Res.string.ea3_charging_until), own.chargingUntil) { onPick(false) }
    Divider()
    PromptField(stringResource(Res.string.ea3_prompt), own.chargingPrompt, Entry3TriggerPrompts.CHARGING) { p -> onUpdate.ea3 { it.copy(chargingPrompt = p) } }
}

@Composable
private fun Entry3CarRows(own: EntryAutomation3Settings, onUpdate: ((AppSettings) -> AppSettings) -> Unit, phone: Entry3Phone?) {
    Divider()
    SwitchRow(
        title = stringResource(Res.string.ea3_car),
        detail = stringResource(Res.string.ea3_car_detail),
        checked = own.carTrigger,
        onCheckedChange = { on ->
            onUpdate.ea3 { it.copy(carTrigger = on) }
            // Nearby devices is asked for only when the trigger is turned on.
            if (on && phone != null && !phone.bluetoothAllowed) phone.askBluetooth()
        },
        icon = Lucide.Bluetooth,
    )
    if (!own.carTrigger) return
    if (phone != null && !phone.bluetoothAllowed) {
        Divider()
        ActionRow(stringResource(Res.string.ea3_car_allow), Lucide.Bluetooth, phone::askBluetooth)
    }
    Divider()
    val voice = stringResource(Res.string.ea3_car_voice)
    val prompt = stringResource(Res.string.ea3_car_prompt_action)
    Field(stringResource(Res.string.ea3_car_action)) {
        SegmentedControl(
            options = EntryAutomation3CarAction.entries,
            selected = own.carAction,
            onSelect = { a -> onUpdate.ea3 { it.copy(carAction = a) } },
            optionLabel = { if (it == EntryAutomation3CarAction.VoiceChat) voice else prompt },
            modifier = Modifier.fillMaxWidth(),
        )
    }
    if (own.carAction == EntryAutomation3CarAction.VoiceChat) {
        Note(stringResource(if (phone?.overlayAllowed == true) Res.string.ea3_car_voice_direct else Res.string.ea3_car_voice_tap))
        Divider()
        SwitchRow(
            title = stringResource(Res.string.ea3_car_end),
            detail = stringResource(Res.string.ea3_car_end_detail),
            checked = own.carEndOnDisconnect,
            onCheckedChange = { on -> onUpdate.ea3 { it.copy(carEndOnDisconnect = on) } },
        )
    } else {
        Divider()
        PromptField(stringResource(Res.string.ea3_prompt), own.carPrompt, Entry3TriggerPrompts.CAR) { p -> onUpdate.ea3 { it.copy(carPrompt = p) } }
    }
    Divider()
    Note(stringResource(if (own.carDevices.isEmpty()) Res.string.ea3_car_any else Res.string.ea3_car_picked))
    val devices = remember(phone) { phone?.pairedDevices().orEmpty() }
    devices.forEach { device ->
        SwitchRow(
            title = device.name,
            detail = if (device.car) stringResource(Res.string.ea3_car_kit) else null,
            checked = own.carDevices.any { it.equals(device.address, ignoreCase = true) },
            onCheckedChange = { on ->
                onUpdate.ea3 {
                    val picked = on
                    val addresses = if (picked) (it.carDevices + device.address).distinct() else it.carDevices.filterNot { a -> a.equals(device.address, ignoreCase = true) }
                    val names = if (picked) (it.carDeviceNames + device.name).distinct() else it.carDeviceNames - device.name
                    it.copy(carDevices = addresses, carDeviceNames = names)
                }
            },
        )
    }
}

@Composable
private fun Entry3MeetingRows(own: EntryAutomation3Settings, onUpdate: ((AppSettings) -> AppSettings) -> Unit, phone: Entry3Phone?) {
    Divider()
    SwitchRow(
        title = stringResource(Res.string.ea3_meeting),
        detail = stringResource(Res.string.ea3_meeting_detail),
        checked = own.meetingTrigger,
        onCheckedChange = { on ->
            onUpdate.ea3 { it.copy(meetingTrigger = on) }
            if (on && phone != null && !phone.calendarAllowed) phone.askCalendar()
        },
        icon = Lucide.CalendarCheck,
    )
    if (!own.meetingTrigger) return
    if (phone != null && !phone.calendarAllowed) {
        Divider()
        ActionRow(stringResource(Res.string.ea3_meeting_allow), Lucide.CalendarCheck, phone::askCalendar)
    }
    Divider()
    PromptField(stringResource(Res.string.ea3_prompt), own.meetingPrompt, Entry3TriggerPrompts.MEETING) { p -> onUpdate.ea3 { it.copy(meetingPrompt = p) } }
}

/** A trigger's prompt, saved a moment after typing stops; blank sends [placeholder]. */
@OptIn(FlowPreview::class)
@Composable
private fun PromptField(title: String, value: String, placeholder: String, onSave: (String) -> Unit) {
    val state = rememberTextFieldState(value)
    val saved by rememberUpdatedState(value)
    val save by rememberUpdatedState(onSave)
    LaunchedEffect(state) {
        snapshotFlow { state.text.toString() }.distinctUntilChanged().debounce(PROMPT_SETTLE_MS).collect { typed ->
            if (typed != saved) save(typed)
        }
    }
    Field(title, detail = stringResource(Res.string.ea3_prompt_detail)) {
        TextField(state, Modifier.fillMaxWidth(), placeholder = placeholder)
    }
}

/** A night window, as Settings shows it: \"21:00–02:00\". */
internal fun entry3Window(own: EntryAutomation3Settings): String = clockTime(own.chargingFrom) + "–" + clockTime(own.chargingUntil)

private val COOLDOWNS = listOf(15, 30, 60, 120)
private val WIDGET_MINUTES = listOf(30, 60, 120)
private const val PROMPT_SETTLE_MS = 400L

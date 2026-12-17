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
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.composables.icons.lucide.Keyboard
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.ShieldAlert
import com.composables.icons.lucide.SlidersHorizontal
import com.composables.icons.lucide.SquareTerminal
import com.composables.icons.lucide.Volume2
import com.composeunstyled.Text
import com.composeunstyled.theme.Theme
import dev.hermeskotlin.core.settings.AppSettings
import dev.hermeskotlin.core.settings.SensitiveControlSettings
import dev.hermeskotlin.core.settings.SensitiveTalkKeyButton
import dev.hermeskotlin.core.settings.SensitiveTalkKeyGestureKind
import dev.hermeskotlin.designsystem.*
import dev.hermeskotlin.designsystem.components.*
import dev.hermeskotlin.ui.PlatformBackHandler
import dev.hermeskotlin.ui.isDesktop
import dev.hermeskotlin.ui.resources.*
import dev.hermeskotlin.ui.sensitivecontrol.SensitiveControlPhone
import dev.hermeskotlin.ui.sensitivecontrol.SensitiveTermuxContract
import dev.hermeskotlin.ui.sensitivecontrol.rememberSensitiveControlPhone
import dev.hermeskotlin.ui.sessions.SubpageHeader
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import org.jetbrains.compose.resources.stringResource

/** Whether Settings › Phone › Sensitive powers is open; the settings page draws it over itself. */
internal object SensitiveControlNav {
    var open by mutableStateOf(false)
}

/** The row in Settings › Phone that opens [SensitiveControlSettingsView]. Phone only. */
@Composable
internal fun SensitiveControlSettingsEntry(settings: AppSettings) {
    if (isDesktop) return
    val own = settings.sensitiveControl
    val on = listOf(own.keyboard, own.talkKey, own.termux).count { it }
    Divider()
    NavRow(
        title = stringResource(Res.string.sc_title),
        detail = if (on == 0) stringResource(Res.string.sc_entry_detail) else stringResource(Res.string.sc_entry_detail_on, on),
        icon = Lucide.ShieldAlert,
        onClick = { SensitiveControlNav.open = true },
    )
}

/** The page, over the settings page while [SensitiveControlNav.open]. */
@Composable
internal fun SensitiveControlSettingsOverlay(settings: AppSettings, onUpdate: ((AppSettings) -> AppSettings) -> Unit) {
    if (!SensitiveControlNav.open || isDesktop) return
    PlatformBackHandler(enabled = true) { SensitiveControlNav.open = false }
    SensitiveControlSettingsView(settings, onUpdate, phone = rememberSensitiveControlPhone(), onBack = { SensitiveControlNav.open = false })
}

private fun (((AppSettings) -> AppSettings) -> Unit).sc(change: (SensitiveControlSettings) -> SensitiveControlSettings) =
    this { it.copy(sensitiveControl = change(it.sensitiveControl)) }

/**
 * Settings › Phone › Sensitive powers: the Hermes keyboard, the talk key and Run in Termux. Each is off, says what it
 * allows before it's turned on, and then shows the step Android still needs. Stateless, so previews can draw it
 * ([phone] null draws no step rows).
 */
@Composable
internal fun SensitiveControlSettingsView(
    settings: AppSettings,
    onUpdate: ((AppSettings) -> AppSettings) -> Unit,
    phone: SensitiveControlPhone?,
    onBack: () -> Unit,
) {
    val own = settings.sensitiveControl
    Box(
        Modifier.fillMaxSize().background(Theme[colors][background]).halo().windowInsetsPadding(WindowInsets.safeDrawing),
        contentAlignment = Alignment.TopCenter,
    ) {
        Column(Modifier.widthIn(max = 640.dp).fillMaxSize()) {
            SubpageHeader(stringResource(Res.string.sc_title), onBack = onBack)
            Column(
                Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(start = 14.dp, end = 14.dp, bottom = 32.dp),
                verticalArrangement = Arrangement.spacedBy(22.dp),
            ) {
                ScNote(stringResource(Res.string.sc_page_note))
                Section(stringResource(Res.string.sc_section_keyboard)) {
                    ScNote(stringResource(Res.string.sc_keyboard_note))
                    SwitchRow(
                        title = stringResource(Res.string.sc_keyboard),
                        detail = stringResource(Res.string.sc_keyboard_detail),
                        checked = own.keyboard,
                        onCheckedChange = { on -> onUpdate.sc { it.copy(keyboard = on) } },
                        icon = Lucide.Keyboard,
                    )
                    if (own.keyboard) {
                        if (phone != null && !phone.keyboardListed) {
                            Divider()
                            ActionRow(stringResource(Res.string.sc_keyboard_list), Lucide.SlidersHorizontal, phone::openKeyboardSettings)
                        } else if (phone != null && !phone.keyboardInUse) {
                            Divider()
                            ActionRow(stringResource(Res.string.sc_keyboard_pick), Lucide.Keyboard, phone::pickKeyboard)
                        }
                        Divider()
                        ScTranslateField(own.keyboardTranslateTo) { lang -> onUpdate.sc { it.copy(keyboardTranslateTo = lang) } }
                        if (own.keyboardTransformsAgreed) {
                            Divider()
                            SwitchRow(
                                title = stringResource(Res.string.sc_keyboard_agreed),
                                detail = stringResource(Res.string.sc_keyboard_agreed_detail),
                                checked = true,
                                onCheckedChange = { on -> if (!on) onUpdate.sc { it.copy(keyboardTransformsAgreed = false) } },
                            )
                        }
                    }
                }

                Section(stringResource(Res.string.sc_section_talk_key)) {
                    ScNote(stringResource(Res.string.sc_talk_key_note))
                    SwitchRow(
                        title = stringResource(Res.string.sc_talk_key),
                        detail = stringResource(Res.string.sc_talk_key_detail),
                        checked = own.talkKey,
                        onCheckedChange = { on -> onUpdate.sc { it.copy(talkKey = on) } },
                        icon = Lucide.Volume2,
                    )
                    if (own.talkKey) {
                        if (phone != null && !phone.talkKeyOn) {
                            Divider()
                            ActionRow(stringResource(Res.string.sc_talk_key_open), Lucide.SlidersHorizontal, phone::openAccessibilitySettings)
                        }
                        Divider()
                        val down = stringResource(Res.string.sc_talk_key_volume_down)
                        val up = stringResource(Res.string.sc_talk_key_volume_up)
                        Field(stringResource(Res.string.sc_talk_key_which)) {
                            SegmentedControl(
                                options = SensitiveTalkKeyButton.entries,
                                selected = own.talkKeyButton,
                                onSelect = { b -> onUpdate.sc { it.copy(talkKeyButton = b) } },
                                optionLabel = { if (it == SensitiveTalkKeyButton.VolumeDown) down else up },
                                modifier = Modifier.fillMaxWidth(),
                            )
                        }
                        Divider()
                        val hold = stringResource(Res.string.sc_talk_key_hold)
                        val twice = stringResource(Res.string.sc_talk_key_twice)
                        Field(
                            stringResource(Res.string.sc_talk_key_gesture),
                            detail = stringResource(
                                if (own.talkKeyGesture == SensitiveTalkKeyGestureKind.Hold) Res.string.sc_talk_key_hold_detail else Res.string.sc_talk_key_twice_detail,
                            ),
                        ) {
                            SegmentedControl(
                                options = SensitiveTalkKeyGestureKind.entries,
                                selected = own.talkKeyGesture,
                                onSelect = { g -> onUpdate.sc { it.copy(talkKeyGesture = g) } },
                                optionLabel = { if (it == SensitiveTalkKeyGestureKind.Hold) hold else twice },
                                modifier = Modifier.fillMaxWidth(),
                            )
                        }
                    }
                }

                Section(stringResource(Res.string.sc_section_termux)) {
                    ScNote(stringResource(Res.string.sc_termux_note))
                    SwitchRow(
                        title = stringResource(Res.string.sc_termux),
                        detail = stringResource(Res.string.sc_termux_detail),
                        checked = own.termux,
                        onCheckedChange = { on -> onUpdate.sc { it.copy(termux = on) } },
                        icon = Lucide.SquareTerminal,
                    )
                    if (own.termux && phone != null) {
                        Divider()
                        when {
                            !phone.termuxInstalled -> ScNote(stringResource(Res.string.sc_termux_missing))
                            !phone.termuxAllowed -> ActionRow(stringResource(Res.string.sc_termux_allow), Lucide.SquareTerminal, phone::askTermux)
                            else -> ScNote(stringResource(Res.string.sc_termux_ready))
                        }
                        Divider()
                        ScNote(stringResource(Res.string.sc_termux_setup, SensitiveTermuxContract.ALLOW_EXTERNAL_APPS))
                    }
                }
            }
        }
    }
}

@Composable
private fun ScNote(said: String) {
    Text(said, style = Theme[typography][bodySmall], color = Theme[colors][textTertiary], modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp))
}

/** Translate's language, saved a moment after typing stops. */
@OptIn(FlowPreview::class)
@Composable
private fun ScTranslateField(value: String, onSave: (String) -> Unit) {
    val state = rememberTextFieldState(value)
    val saved by rememberUpdatedState(value)
    val save by rememberUpdatedState(onSave)
    LaunchedEffect(state) {
        snapshotFlow { state.text.toString().trim() }.distinctUntilChanged().debounce(600).collect { typed ->
            if (typed.isNotEmpty() && typed != saved) save(typed.take(60))
        }
    }
    Field(stringResource(Res.string.sc_keyboard_translate), detail = stringResource(Res.string.sc_keyboard_translate_detail)) {
        TextField(state, Modifier.fillMaxWidth(), placeholder = "English")
    }
}

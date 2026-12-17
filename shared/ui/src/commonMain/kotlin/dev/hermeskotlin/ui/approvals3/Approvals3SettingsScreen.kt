package dev.hermeskotlin.ui.approvals3

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.composables.icons.lucide.BellRing
import com.composables.icons.lucide.CircleStop
import com.composables.icons.lucide.History
import com.composables.icons.lucide.Languages
import com.composables.icons.lucide.ListChecks
import com.composables.icons.lucide.Lock
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.Mic
import com.composables.icons.lucide.PhoneIncoming
import com.composables.icons.lucide.ShieldCheck
import com.composables.icons.lucide.Timer
import com.composeunstyled.theme.Theme
import dev.hermeskotlin.core.approvals3.EmergencyStop
import dev.hermeskotlin.core.approvals3.EmergencyStopLevel
import dev.hermeskotlin.core.gateway.SavedGateway
import dev.hermeskotlin.core.settings.AppSettings
import dev.hermeskotlin.core.settings.Approvals3Confirm
import dev.hermeskotlin.designsystem.*
import dev.hermeskotlin.designsystem.components.*
import dev.hermeskotlin.ui.PlatformBackHandler
import dev.hermeskotlin.ui.isDesktop
import dev.hermeskotlin.ui.resources.*
import dev.hermeskotlin.ui.sessions.SubpageHeader
import dev.hermeskotlin.ui.settings.Divider
import dev.hermeskotlin.ui.settings.Field
import dev.hermeskotlin.ui.settings.NavRow
import dev.hermeskotlin.ui.settings.Section
import dev.hermeskotlin.ui.settings.SwitchRow
import org.jetbrains.compose.resources.stringResource

/** Which of this area's pages is open over the settings page. */
internal enum class Approvals3Page { Main, Rules, EmergencyStop, Calls }

/** The page open over Settings, or null; the settings page draws it over itself. */
internal object Approvals3Nav {
    var page by mutableStateOf<Approvals3Page?>(null)
}

/** The row in Settings › Chat that opens Approvals and calls. */
@Composable
internal fun Approvals3SettingsEntry() {
    Divider()
    NavRow(
        title = stringResource(Res.string.approvals3_settings_title),
        detail = stringResource(Res.string.approvals3_settings_entry_detail),
        icon = Lucide.ShieldCheck,
        onClick = { Approvals3Nav.page = Approvals3Page.Main },
    )
}

/** The pages, over the settings page while one is open; [gateway] and [profile] are the ones in use. */
@Composable
internal fun Approvals3SettingsOverlay(
    settings: AppSettings,
    onUpdate: ((AppSettings) -> AppSettings) -> Unit,
    gateway: SavedGateway,
    profile: String?,
) {
    val page = Approvals3Nav.page ?: return
    val back = { Approvals3Nav.page = if (page == Approvals3Page.Main) null else Approvals3Page.Main }
    PlatformBackHandler(enabled = true) { back() }
    when (page) {
        Approvals3Page.Main -> Approvals3SettingsView(settings, onUpdate, onBack = back, stop = remember { approvals3Koin<EmergencyStop>() })
        Approvals3Page.Rules -> Approvals3RulesPage(gateway, profile, onBack = back)
        Approvals3Page.EmergencyStop -> Approvals3EmergencyStopPage(onBack = back)
        Approvals3Page.Calls -> Approvals3RecentCallsPage(onBack = back)
    }
}

/** A page of this area: the settings page's background and width, a header with Back, and a scrolling column. */
@Composable
internal fun Approvals3PageFrame(title: String, onBack: () -> Unit, content: @Composable () -> Unit) {
    Box(
        Modifier
            .fillMaxSize()
            .background(Theme[colors][background])
            .halo()
            .windowInsetsPadding(WindowInsets.safeDrawing),
        contentAlignment = Alignment.TopCenter,
    ) {
        Column(Modifier.widthIn(max = 640.dp).fillMaxSize()) {
            SubpageHeader(title, onBack = onBack)
            Column(
                Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(start = 14.dp, end = 14.dp, bottom = 32.dp),
                verticalArrangement = Arrangement.spacedBy(22.dp),
            ) {
                content()
            }
        }
    }
}

/**
 * Settings › Chat › Approvals and calls: the countdown and reminder, slide to approve, the fingerprint before Allow,
 * answering by voice, Chinese reasons, the always-allow rules, the emergency stop, and calls from Hermes. Stateless
 * but for the emergency stop's state, so previews can draw it.
 */
@Composable
internal fun Approvals3SettingsView(
    settings: AppSettings,
    onUpdate: ((AppSettings) -> AppSettings) -> Unit,
    onBack: () -> Unit,
    desktop: Boolean = isDesktop,
    stop: EmergencyStop? = null,
) {
    val a = settings.approvals3
    val phone = settings.approvals3Phone
    Approvals3PageFrame(stringResource(Res.string.approvals3_settings_title), onBack) {
        Section(stringResource(Res.string.approvals3_section_approvals)) {
            SwitchRow(
                title = stringResource(Res.string.approvals3_countdown),
                detail = stringResource(Res.string.approvals3_countdown_detail),
                checked = a.countdown,
                onCheckedChange = { on -> onUpdate { it.copy(approvals3 = it.approvals3.copy(countdown = on)) } },
                icon = Lucide.Timer,
            )
            if (!desktop) {
                Divider()
                SwitchRow(
                    title = stringResource(Res.string.approvals3_reminder),
                    detail = stringResource(Res.string.approvals3_reminder_detail),
                    checked = a.reminder,
                    onCheckedChange = { on -> onUpdate { it.copy(approvals3 = it.approvals3.copy(reminder = on)) } },
                    icon = Lucide.BellRing,
                )
            }
            Divider()
            SwitchRow(
                title = stringResource(Res.string.approvals3_slide),
                detail = stringResource(Res.string.approvals3_slide_detail),
                checked = a.slideToApprove,
                onCheckedChange = { on -> onUpdate { it.copy(approvals3 = it.approvals3.copy(slideToApprove = on)) } },
                icon = Lucide.ShieldCheck,
            )
            Divider()
            SwitchRow(
                title = stringResource(Res.string.approvals3_voice),
                detail = stringResource(Res.string.approvals3_voice_detail),
                checked = a.voiceTriage,
                onCheckedChange = { on -> onUpdate { it.copy(approvals3 = it.approvals3.copy(voiceTriage = on)) } },
                icon = Lucide.Mic,
            )
            Divider()
            SwitchRow(
                title = stringResource(Res.string.approvals3_translate),
                detail = stringResource(Res.string.approvals3_translate_detail),
                checked = a.translateReasons,
                onCheckedChange = { on -> onUpdate { it.copy(approvals3 = it.approvals3.copy(translateReasons = on)) } },
                icon = Lucide.Languages,
            )
            Divider()
            NavRow(
                title = stringResource(Res.string.approvals3_rules),
                detail = stringResource(Res.string.approvals3_rules_detail),
                icon = Lucide.ListChecks,
                onClick = { Approvals3Nav.page = Approvals3Page.Rules },
            )
        }

        if (!desktop) {
            Section(stringResource(Res.string.approvals3_section_confirm)) {
                val labels = mapOf(
                    Approvals3Confirm.Off to stringResource(Res.string.approvals3_confirm_off),
                    Approvals3Confirm.FirstInChat to stringResource(Res.string.approvals3_confirm_first),
                    Approvals3Confirm.EveryAllow to stringResource(Res.string.approvals3_confirm_every),
                )
                Field(stringResource(Res.string.approvals3_confirm), detail = stringResource(Res.string.approvals3_confirm_setting_detail)) {
                    SegmentedControl(
                        options = Approvals3Confirm.entries,
                        selected = phone.confirmAllow,
                        onSelect = { pick -> onUpdate { it.copy(approvals3Phone = it.approvals3Phone.copy(confirmAllow = pick)) } },
                        optionLabel = { labels.getValue(it) },
                    )
                }
                Divider()
                SwitchRow(
                    title = stringResource(Res.string.approvals3_lock_screen_off),
                    detail = stringResource(if (settings.appLock) Res.string.approvals3_lock_screen_off_detail else Res.string.approvals3_lock_needs_app_lock),
                    checked = phone.lockOnScreenOff,
                    onCheckedChange = { on -> onUpdate { it.copy(approvals3Phone = it.approvals3Phone.copy(lockOnScreenOff = on)) } },
                    icon = Lucide.Lock,
                    enabled = settings.appLock || phone.lockOnScreenOff,
                )
            }
        }

        Section(stringResource(Res.string.approvals3_section_stop)) {
            val state = stop?.state?.collectAsState()?.value
            NavRow(
                title = stringResource(Res.string.approvals3_stop_title),
                detail = when (state?.level) {
                    EmergencyStopLevel.PhoneActions -> stringResource(Res.string.approvals3_stop_on_phone)
                    EmergencyStopLevel.Everything -> stringResource(Res.string.approvals3_stop_on_all)
                    else -> stringResource(Res.string.approvals3_stop_entry_detail)
                },
                icon = Lucide.CircleStop,
                onClick = { Approvals3Nav.page = Approvals3Page.EmergencyStop },
            )
        }

        if (!desktop) {
            Section(stringResource(Res.string.approvals3_section_calls)) {
                val seconds = listOf(0, 5, 10, 20)
                val off = stringResource(Res.string.approvals3_auto_answer_off)
                val secondsLabel = seconds.associateWith { if (it == 0) off else "$it s" }
                Field(stringResource(Res.string.approvals3_auto_answer), detail = stringResource(Res.string.approvals3_auto_answer_detail)) {
                    SegmentedControl(
                        options = seconds,
                        selected = phone.autoAnswerSeconds.takeIf { it in seconds } ?: 0,
                        onSelect = { pick -> onUpdate { it.copy(approvals3Phone = it.approvals3Phone.copy(autoAnswerSeconds = pick)) } },
                        optionLabel = { secondsLabel.getValue(it) },
                    )
                }
                Approvals3RingtoneRows(phone, onUpdate)
                Divider()
                SwitchRow(
                    title = stringResource(Res.string.approvals3_missed),
                    detail = stringResource(Res.string.approvals3_missed_detail),
                    checked = phone.missedCallNotices,
                    onCheckedChange = { on -> onUpdate { it.copy(approvals3Phone = it.approvals3Phone.copy(missedCallNotices = on)) } },
                    icon = Lucide.PhoneIncoming,
                )
                Divider()
                NavRow(
                    title = stringResource(Res.string.approvals3_recent_calls),
                    detail = stringResource(Res.string.approvals3_recent_calls_detail),
                    icon = Lucide.History,
                    onClick = { Approvals3Nav.page = Approvals3Page.Calls },
                )
            }
        }
    }
}

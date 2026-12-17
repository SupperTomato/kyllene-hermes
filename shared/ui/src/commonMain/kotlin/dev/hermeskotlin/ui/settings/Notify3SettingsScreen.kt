package dev.hermeskotlin.ui.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import com.composables.icons.lucide.Bot
import com.composables.icons.lucide.CalendarClock
import com.composables.icons.lucide.Copy
import com.composables.icons.lucide.EyeOff
import com.composables.icons.lucide.SquareKanban
import com.composables.icons.lucide.ListOrdered
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.MessageCircle
import com.composables.icons.lucide.Send
import com.composables.icons.lucide.Server
import com.composables.icons.lucide.SlidersHorizontal
import com.composables.icons.lucide.Vibrate
import com.composables.icons.lucide.Volume2
import com.composables.icons.lucide.Webhook
import com.composeunstyled.Text
import com.composeunstyled.theme.Theme
import dev.hermeskotlin.core.notify3.Notify3CuePlayer
import dev.hermeskotlin.core.notify3.Notify3DesktopReplies
import dev.hermeskotlin.core.notify3.Notify3HookEvent
import dev.hermeskotlin.core.notify3.Notify3QuietMode
import dev.hermeskotlin.core.notify3.Notify3Tester
import dev.hermeskotlin.core.notify3.Notify3Tone
import dev.hermeskotlin.core.settings.AppSettings
import dev.hermeskotlin.core.settings.pushServerOrDefault
import dev.hermeskotlin.designsystem.*
import dev.hermeskotlin.designsystem.background
import dev.hermeskotlin.designsystem.components.*
import dev.hermeskotlin.ui.PlatformBackHandler
import dev.hermeskotlin.ui.isDesktop
import dev.hermeskotlin.ui.resources.*
import dev.hermeskotlin.ui.sessions.SubpageHeader
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.stringResource
import org.koin.mp.KoinPlatform

/** Whether Settings › Notifications › More notification settings is open; the settings page draws it over itself. */
internal object Notify3SettingsNav {
    var open by mutableStateOf(false)
}

/** The row in Settings › Notifications that opens the rest of them ([Notify3SettingsView]). */
@Composable
internal fun Notify3SettingsEntry() {
    Divider()
    NavRow(
        title = stringResource(Res.string.notify3_more_settings),
        detail = stringResource(if (isDesktop) Res.string.notify3_more_settings_detail_desktop else Res.string.notify3_more_settings_detail),
        icon = Lucide.SlidersHorizontal,
        onClick = { Notify3SettingsNav.open = true },
    )
}

/** The page, over the settings page while [Notify3SettingsNav.open]. */
@Composable
internal fun Notify3SettingsOverlay(settings: AppSettings, onUpdate: ((AppSettings) -> AppSettings) -> Unit) {
    if (!Notify3SettingsNav.open) return
    PlatformBackHandler(enabled = true) { Notify3SettingsNav.open = false }
    val tester = remember { koinOrNull<Notify3Tester>() }
    val player = remember { koinOrNull<Notify3CuePlayer>() }
    Notify3SettingsView(settings, onUpdate, onBack = { Notify3SettingsNav.open = false }, tester = tester, player = player)
}

/**
 * Settings › Notifications › More notification settings: what to be told of (automations, gateway status, sub-agents,
 * Kanban, queued prompts), replies to a computer's prompts, quiet hours with a digest and a daily cap, hiding what
 * notifications say, chat bubbles, the reply-finished sound and the turn's buzzes, and push through the gateway's
 * shell hooks. Stateless but for its dialogs, so previews can draw it.
 */
@Composable
internal fun Notify3SettingsView(
    settings: AppSettings,
    onUpdate: ((AppSettings) -> AppSettings) -> Unit,
    onBack: () -> Unit,
    desktop: Boolean = isDesktop,
    tester: Notify3Tester? = null,
    player: Notify3CuePlayer? = null,
) {
    var picking by remember { mutableStateOf<Boolean?>(null) }
    var testSent by remember { mutableStateOf<Boolean?>(null) }
    QuietTimeDialog(start = picking, from = settings.quietFrom, until = settings.quietUntil, onDismiss = { picking = null }) { start, minute ->
        onUpdate { if (start) it.copy(quietFrom = minute) else it.copy(quietUntil = minute) }
        picking = null
    }
    Box(
        Modifier
            .fillMaxSize()
            .background(Theme[colors][background])
            .halo()
            .windowInsetsPadding(WindowInsets.safeDrawing),
        contentAlignment = Alignment.TopCenter,
    ) {
        Column(Modifier.widthIn(max = 640.dp).fillMaxSize()) {
            SubpageHeader(stringResource(Res.string.notify3_more_settings), onBack = onBack)
            Column(
                Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(start = 14.dp, end = 14.dp, bottom = 32.dp),
                verticalArrangement = Arrangement.spacedBy(22.dp),
            ) {
                Section(stringResource(Res.string.notify3_section_about)) {
                    SwitchRow(
                        title = stringResource(Res.string.notify3_automations),
                        detail = stringResource(Res.string.notify3_automations_detail),
                        checked = settings.notifyAutomations,
                        onCheckedChange = { on -> onUpdate { it.copy(notifyAutomations = on) } },
                        icon = Lucide.CalendarClock,
                    )
                    if (!desktop) {
                        Divider()
                        SwitchRow(
                            title = stringResource(Res.string.notify3_gateway_status),
                            detail = stringResource(Res.string.notify3_gateway_status_detail),
                            checked = settings.notifyGatewayStatus,
                            onCheckedChange = { on -> onUpdate { it.copy(notifyGatewayStatus = on) } },
                            icon = Lucide.Server,
                        )
                        Divider()
                        SwitchRow(
                            title = stringResource(Res.string.notify3_subagents),
                            detail = stringResource(Res.string.notify3_subagents_detail),
                            checked = settings.notifySubagents,
                            onCheckedChange = { on -> onUpdate { it.copy(notifySubagents = on) } },
                            icon = Lucide.Bot,
                        )
                        Divider()
                        SwitchRow(
                            title = stringResource(Res.string.notify3_kanban),
                            detail = stringResource(Res.string.notify3_kanban_detail),
                            checked = settings.notifyKanban,
                            onCheckedChange = { on -> onUpdate { it.copy(notifyKanban = on) } },
                            icon = Lucide.SquareKanban,
                        )
                        Divider()
                        SwitchRow(
                            title = stringResource(Res.string.notify3_queued),
                            detail = stringResource(Res.string.notify3_queued_detail),
                            checked = settings.notifyQueuedPrompts,
                            onCheckedChange = { on -> onUpdate { it.copy(notifyQueuedPrompts = on) } },
                            icon = Lucide.ListOrdered,
                        )
                    }
                    if (tester != null) {
                        Divider()
                        ActionRow(
                            when (testSent) {
                                true -> stringResource(Res.string.notify3_test_sent)
                                false -> stringResource(Res.string.notify3_test_failed)
                                null -> stringResource(Res.string.notify3_send_test)
                            },
                            Lucide.Send,
                        ) { testSent = tester.sendTest() }
                    }
                }

                if (!desktop) {
                    Section(stringResource(Res.string.notify3_section_desktop)) {
                        val labels = Notify3DesktopReplies.entries.associateWith { desktopRepliesLabel(it) }
                        Field(stringResource(Res.string.notify3_desktop_replies), detail = stringResource(Res.string.notify3_desktop_replies_detail)) {
                            SegmentedControl(
                                options = Notify3DesktopReplies.entries,
                                selected = settings.notifyDesktopReplies,
                                onSelect = { pick -> onUpdate { it.copy(notifyDesktopReplies = pick) } },
                                optionLabel = { labels.getValue(it) },
                            )
                        }
                    }

                    Section(stringResource(Res.string.notify3_section_quiet)) {
                        val labels = Notify3QuietMode.entries.associateWith { quietModeLabel(it) }
                        Field(stringResource(Res.string.notify3_quiet), detail = stringResource(quietModeDetail(settings.notifyQuietMode))) {
                            SegmentedControl(
                                options = Notify3QuietMode.entries,
                                selected = settings.notifyQuietMode,
                                onSelect = { pick -> onUpdate { it.copy(notifyQuietMode = pick) } },
                                optionLabel = { labels.getValue(it) },
                            )
                        }
                        if (settings.notifyQuietMode != Notify3QuietMode.Off) {
                            Divider()
                            TimeRow(stringResource(Res.string.phone_quiet_starts), settings.quietFrom) { picking = true }
                            Divider()
                            TimeRow(stringResource(Res.string.phone_quiet_ends), settings.quietUntil) { picking = false }
                        }
                        Divider()
                        val off = stringResource(Res.string.notify3_cap_none)
                        Field(stringResource(Res.string.notify3_cap), detail = stringResource(Res.string.notify3_cap_detail)) {
                            SegmentedControl(
                                options = CAPS,
                                selected = CAPS.lastOrNull { it <= settings.notifyDailyCap } ?: 0,
                                onSelect = { cap -> onUpdate { it.copy(notifyDailyCap = cap) } },
                                optionLabel = { if (it == 0) off else it.toString() },
                            )
                        }
                    }
                }

                Section(stringResource(Res.string.notify3_section_privacy)) {
                    if (!desktop) {
                        SwitchRow(
                            title = stringResource(Res.string.notify3_hide_content),
                            detail = stringResource(Res.string.notify3_hide_content_detail),
                            checked = settings.notifyHideContent,
                            onCheckedChange = { on -> onUpdate { it.copy(notifyHideContent = on) } },
                            icon = Lucide.EyeOff,
                        )
                        Divider()
                        SwitchRow(
                            title = stringResource(Res.string.notify3_bubbles),
                            detail = stringResource(Res.string.notify3_bubbles_detail),
                            checked = settings.notifyBubbles,
                            onCheckedChange = { on -> onUpdate { it.copy(notifyBubbles = on) } },
                            icon = Lucide.MessageCircle,
                        )
                        Divider()
                    }
                    SwitchRow(
                        title = stringResource(Res.string.notify3_reply_sound),
                        detail = stringResource(Res.string.notify3_reply_sound_detail),
                        checked = settings.replyFinishedSound,
                        onCheckedChange = { on -> onUpdate { it.copy(replyFinishedSound = on) } },
                        icon = Lucide.Volume2,
                    )
                    if (settings.replyFinishedSound) {
                        Divider()
                        val labels = Notify3Tone.entries.associateWith { toneLabel(it) }
                        Field(stringResource(Res.string.notify3_tone)) {
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                                Box(Modifier.weight(1f)) {
                                    SegmentedControl(
                                        options = Notify3Tone.entries,
                                        selected = settings.replyFinishedTone,
                                        onSelect = { tone ->
                                            onUpdate { it.copy(replyFinishedTone = tone) }
                                            player?.tone(tone)
                                        },
                                        optionLabel = { labels.getValue(it) },
                                    )
                                }
                                if (player != null) {
                                    Button(stringResource(Res.string.notify3_tone_preview), onClick = { player.tone(settings.replyFinishedTone) }, variant = ButtonVariant.Secondary, size = ButtonSize.Small)
                                }
                            }
                        }
                    }
                    if (!desktop) {
                        Divider()
                        SwitchRow(
                            title = stringResource(Res.string.notify3_haptics),
                            detail = stringResource(Res.string.notify3_haptics_detail),
                            checked = settings.turnHaptics,
                            onCheckedChange = { on -> onUpdate { it.copy(turnHaptics = on) } },
                            icon = Lucide.Vibrate,
                        )
                    }
                }

                if (!desktop) Notify3HookSection(settings, onUpdate)
            }
        }
    }
}

/** Push through shell hooks: on, it makes this phone's topic and shows what goes into the gateway's config. */
@Composable
private fun Notify3HookSection(settings: AppSettings, onUpdate: ((AppSettings) -> AppSettings) -> Unit) {
    val clipboard = LocalClipboard.current
    val scope = rememberCoroutineScope()
    var copied by remember { mutableStateOf(false) }
    Section(stringResource(Res.string.notify3_section_hooks)) {
        val on = settings.hookPushTopic.isNotBlank()
        SwitchRow(
            title = stringResource(Res.string.notify3_hooks),
            detail = stringResource(Res.string.notify3_hooks_detail),
            checked = on,
            onCheckedChange = { want ->
                copied = false
                onUpdate { it.copy(hookPushTopic = if (want) Notify3HookEvent.newTopic() else "") }
            },
            icon = Lucide.Webhook,
        )
        if (on) {
            Divider()
            val url = settings.pushServerOrDefault().trimEnd('/') + "/" + settings.hookPushTopic
            val snippet = notify3HookSnippet(url)
            Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(stringResource(Res.string.notify3_hooks_setup), style = Theme[typography][bodySmall], color = Theme[colors][textTertiary])
                Text(
                    snippet,
                    style = Theme[typography][bodySmall].copy(fontFamily = FontFamily.Monospace),
                    color = Theme[colors][text],
                    modifier = Modifier.fillMaxWidth().background(Theme[colors][surface]).padding(10.dp),
                )
                Button(
                    stringResource(if (copied) Res.string.notify3_hooks_copied else Res.string.notify3_hooks_copy),
                    onClick = {
                        scope.launch {
                            clipboard.setClipEntry(plainTextClipEntry(snippet))
                            copied = true
                        }
                    },
                    variant = ButtonVariant.Secondary,
                    size = ButtonSize.Small,
                    leadingIcon = Lucide.Copy,
                )
            }
        }
    }
}

/**
 * The `hooks:` block for the gateway's `config.yaml`: the four events, each running the script from
 * `docs/notifications3-gateway.md` with this phone's topic URL. The hooks send only ids, never text.
 */
internal fun notify3HookSnippet(topicUrl: String): String {
    val command = "python3 ~/.hermes/hooks/kyllene-hook-push.py $topicUrl"
    return listOf("on_session_end", "on_human_input_request", "kanban_task_completed", "kanban_task_blocked")
        .joinToString("\n", prefix = "hooks:\n") { event -> "  $event:\n    - command: \"$command\"\n      timeout: 10" }
}

@Composable
private fun desktopRepliesLabel(value: Notify3DesktopReplies): String = stringResource(
    when (value) {
        Notify3DesktopReplies.Always -> Res.string.notify3_desktop_always
        Notify3DesktopReplies.WhenAway -> Res.string.notify3_desktop_away
        Notify3DesktopReplies.Never -> Res.string.notify3_desktop_never
    },
)

@Composable
private fun quietModeLabel(value: Notify3QuietMode): String = stringResource(
    when (value) {
        Notify3QuietMode.Off -> Res.string.notify3_quiet_off
        Notify3QuietMode.Silent -> Res.string.notify3_quiet_silent
        Notify3QuietMode.Digest -> Res.string.notify3_quiet_digest
    },
)

private fun quietModeDetail(value: Notify3QuietMode) = when (value) {
    Notify3QuietMode.Off -> Res.string.notify3_quiet_off_detail
    Notify3QuietMode.Silent -> Res.string.notify3_quiet_silent_detail
    Notify3QuietMode.Digest -> Res.string.notify3_quiet_digest_detail
}

@Composable
private fun toneLabel(value: Notify3Tone): String = stringResource(
    when (value) {
        Notify3Tone.Chime -> Res.string.notify3_tone_chime
        Notify3Tone.Ding -> Res.string.notify3_tone_ding
        Notify3Tone.Pop -> Res.string.notify3_tone_pop
    },
)

/** The daily caps offered: none, or after this many notifications a day the rest arrive silently. */
private val CAPS = listOf(0, 10, 25, 50)

/** [T] from the app's Koin graph; null where there's none (a preview, a test without Koin). */
private inline fun <reified T : Any> koinOrNull(): T? = runCatching { KoinPlatform.getKoinOrNull()?.getOrNull<T>() }.getOrNull()

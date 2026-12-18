package dev.hermeskotlin.ui.settings

import com.composables.icons.lucide.TriangleAlert
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.border
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import com.composables.icons.lucide.BatteryWarning
import com.composables.icons.lucide.Bell
import com.composables.icons.lucide.BellRing
import com.composables.icons.lucide.ChevronDown
import com.composables.icons.lucide.ChevronUp
import com.composables.icons.lucide.EyeOff
import com.composables.icons.lucide.Forward
import com.composables.icons.lucide.KeyRound
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.MessageSquareReply
import com.composables.icons.lucide.MessageSquareText
import com.composables.icons.lucide.MessagesSquare
import com.composables.icons.lucide.Radar
import com.composables.icons.lucide.ShieldCheck
import com.composables.icons.lucide.SlidersHorizontal
import com.composables.icons.lucide.Trash2
import com.composeunstyled.Text
import com.composeunstyled.UnstyledIcon
import com.composeunstyled.theme.Theme
import dev.hermeskotlin.core.messages4.ForwardMode
import dev.hermeskotlin.core.messages4.ForwardStats
import dev.hermeskotlin.core.messages4.Messages4Numbers
import dev.hermeskotlin.core.messages4.Messages4Settings
import dev.hermeskotlin.core.messages4.NoticeForwarder
import dev.hermeskotlin.core.messages4.WatchRule
import dev.hermeskotlin.core.messages4.WatchRules
import dev.hermeskotlin.core.phone.PhoneTool
import dev.hermeskotlin.core.settings.*
import dev.hermeskotlin.designsystem.*
import dev.hermeskotlin.designsystem.components.*
import dev.hermeskotlin.ui.PlatformBackHandler
import dev.hermeskotlin.ui.components.ScreenScaffold
import dev.hermeskotlin.ui.isDesktop
import dev.hermeskotlin.ui.resources.*
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.stringResource

/** Whether Settings › Phone › Messages and notifications is open; the settings page draws it over itself. */
internal object Messages4Nav {
    var open by mutableStateOf(false)
}

private fun (((AppSettings) -> AppSettings) -> Unit).m4(change: (Messages4Settings) -> Messages4Settings) =
    this { it.copy(messages4 = change(it.messages4)) }

/** How many of the page's features are on, for its row's line. */
internal fun messages4OnCount(own: Messages4Settings): Int =
    listOf(own.replies, own.forward, own.relay, own.readApps.isNotEmpty(), own.otpReveal, own.textPrivate, own.smsKeepDays > 0).count { it }

/** The row in Settings › Phone that opens [Messages4SettingsView]. Phone only. */
@Composable
internal fun Messages4SettingsEntry(settings: AppSettings) {
    if (isDesktop) return
    val on = messages4OnCount(settings.messages4)
    Divider()
    NavRow(
        title = stringResource(Res.string.m4ui_title),
        detail = if (on == 0) stringResource(Res.string.m4ui_entry_detail) else stringResource(Res.string.m4ui_entry_detail_on, on),
        icon = Lucide.MessagesSquare,
        onClick = { Messages4Nav.open = true },
    )
}

/** The page, over the settings page while [Messages4Nav.open]. */
@Composable
internal fun Messages4SettingsOverlay(settings: AppSettings, onUpdate: ((AppSettings) -> AppSettings) -> Unit) {
    if (!Messages4Nav.open || isDesktop) return
    PlatformBackHandler(enabled = true) { Messages4Nav.open = false }
    val koin = org.koin.mp.KoinPlatform.getKoinOrNull()
    val rules = koin?.getOrNull<WatchRules>()
    val forwarder = koin?.getOrNull<NoticeForwarder>()
    val scope = rememberCoroutineScope()
    LaunchedEffect(rules, forwarder) {
        runCatching { rules?.load() }
        runCatching { forwarder?.load() }
    }
    val shownRules by (rules?.rules ?: remember { kotlinx.coroutines.flow.MutableStateFlow(emptyList<WatchRule>()) }).collectAsState()
    val stats by (forwarder?.stats ?: remember { kotlinx.coroutines.flow.MutableStateFlow(ForwardStats()) }).collectAsState()
    Messages4SettingsView(
        settings, onUpdate, phone = rememberMessages4Phone(), rules = shownRules, stats = stats,
        onRemoveRule = { id -> scope.launch { runCatching { rules?.remove(id) } } },
        onBack = { Messages4Nav.open = false },
    )
}

/**
 * Settings › Phone › Messages and notifications: what Hermes may read of the phone's texts and other apps'
 * notifications, and what it does with them. Every part is off until turned on, says what it shares and with whom, and
 * asks Android for its permission only then. Stateless, so previews can draw it ([phone] null draws no permission rows).
 */
@Composable
internal fun Messages4SettingsView(
    settings: AppSettings,
    onUpdate: ((AppSettings) -> AppSettings) -> Unit,
    phone: Messages4Phone?,
    rules: List<WatchRule>,
    stats: ForwardStats?,
    onRemoveRule: (String) -> Unit,
    onBack: () -> Unit,
) {
    val own = settings.messages4
    val tools = settings.phoneToolsOn.toSet()
    ScreenScaffold(title = stringResource(Res.string.m4ui_title), onBack = onBack, titleMaxLines = 2) {
        LunaSettingsLook(target = null) {
            Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(20.dp)) {
                Surface(Modifier.fillMaxWidth()) { M4Note(stringResource(Res.string.m4ui_note)) }

                // ---- Privacy for all of it ----
                LunaGroup(stringResource(Res.string.m4ui_section_privacy)) {
                    SwitchRow(
                        title = stringResource(Res.string.m4ui_private),
                        detail = stringResource(Res.string.m4ui_private_detail),
                        checked = own.textPrivate,
                        onCheckedChange = { on -> onUpdate.m4 { it.copy(textPrivate = on) } },
                        icon = Lucide.EyeOff,
                    )
                    Divider()
                    M4Note(stringResource(Res.string.m4ui_codes_note))
                    Divider()
                    SwitchRow(
                        title = stringResource(Res.string.m4ui_reveal),
                        detail = stringResource(Res.string.m4ui_reveal_detail),
                        checked = own.otpReveal,
                        onCheckedChange = { on -> onUpdate.m4 { it.copy(otpReveal = on) } },
                        icon = Lucide.KeyRound,
                    )
                    if (own.otpReveal && PhoneTool.OtpReveal.id !in tools) M4Note(stringResource(Res.string.m4ui_tool_off, stringResource(Res.string.m4ui_tool_reveal)))
                    Divider()
                    M4WordsField(own.blockWords) { words -> onUpdate.m4 { it.copy(blockWords = words) } }
                }

                // ---- Notification access, which most of the page needs ----
                if (phone != null && (own.replies || own.forward || own.readApps.isNotEmpty() || PhoneTool.Watch.id in tools) && !phone.listenerOn) {
                    LunaGroup(null) {
                        M4Note(stringResource(Res.string.m4ui_listener_note))
                        ActionRow(stringResource(Res.string.m4ui_listener_open), Lucide.Bell, phone::openListenerSettings)
                    }
                }

                // ---- [R3-18-6] Notifications Hermes may read ----
                LunaGroup(stringResource(Res.string.m4ui_section_read)) {
                    M4Note(stringResource(Res.string.m4ui_read_note))
                    M4AppPicker(stringResource(Res.string.m4ui_read_apps), Lucide.Bell, own.readApps.toSet(), phone) { app, on ->
                        onUpdate.m4 { it.copy(readApps = if (on) (it.readApps + app).distinct() else it.readApps - app) }
                    }
                    if (own.readApps.isNotEmpty() && PhoneTool.Notifications.id !in tools) M4Note(stringResource(Res.string.m4ui_tool_off, stringResource(Res.string.m4ui_tool_notices)))
                }

                // ---- [B5] Suggested replies ----
                LunaGroup(stringResource(Res.string.m4ui_section_replies)) {
                    SwitchRow(
                        title = stringResource(Res.string.m4ui_replies),
                        detail = stringResource(Res.string.m4ui_replies_detail),
                        checked = own.replies,
                        onCheckedChange = { on -> onUpdate.m4 { it.copy(replies = on) } },
                        icon = Lucide.MessageSquareReply,
                    )
                    if (own.replies) {
                        if (own.textPrivate) M4Note(stringResource(Res.string.m4ui_replies_private))
                        Divider()
                        M4AppPicker(stringResource(Res.string.m4ui_replies_apps), Lucide.MessageSquareReply, own.replyApps.toSet(), phone) { app, on ->
                            onUpdate.m4 { it.copy(replyApps = if (on) (it.replyApps + app).distinct() else it.replyApps - app) }
                        }
                    }
                }

                // ---- [C10] Forward to Hermes ----
                LunaGroup(stringResource(Res.string.m4ui_section_forward)) {
                    SwitchRow(
                        title = stringResource(Res.string.m4ui_forward),
                        detail = stringResource(Res.string.m4ui_forward_detail),
                        checked = own.forward,
                        onCheckedChange = { on -> onUpdate.m4 { it.copy(forward = on) } },
                        icon = Lucide.Forward,
                    )
                    if (own.forward) {
                        Divider()
                        M4AppPicker(stringResource(Res.string.m4ui_forward_apps), Lucide.Forward, own.forwardApps.keys, phone) { app, on ->
                            onUpdate.m4 { it.copy(forwardApps = if (on) it.forwardApps + (app to (it.forwardApps[app] ?: ForwardMode.Metadata.wire)) else it.forwardApps - app) }
                        }
                        val whoLabel = stringResource(Res.string.m4ui_mode_meta)
                        val titleLabel = stringResource(Res.string.m4ui_mode_title)
                        val fullLabel = stringResource(Res.string.m4ui_mode_full)
                        own.forwardApps.keys.sortedBy { phone?.label(it)?.lowercase() ?: it }.forEach { app ->
                            Divider()
                            Field(phone?.label(app) ?: app, stringResource(Res.string.m4ui_forward_mode)) {
                                SegmentedControl(
                                    options = ForwardMode.entries,
                                    selected = own.forwardMode(app) ?: ForwardMode.Metadata,
                                    onSelect = { mode -> onUpdate.m4 { it.copy(forwardApps = it.forwardApps + (app to mode.wire)) } },
                                    optionLabel = { when (it) { ForwardMode.Metadata -> whoLabel; ForwardMode.Title -> titleLabel; ForwardMode.Full -> fullLabel } },
                                    modifier = Modifier.fillMaxWidth(),
                                )
                            }
                        }
                        Divider()
                        val minutes = Messages4Settings.FORWARD_KEEP_CHOICES.associateWith { stringResource(Res.string.m4ui_minutes, it) }
                        Field(stringResource(Res.string.m4ui_forward_keep), stringResource(Res.string.m4ui_forward_keep_detail)) {
                            SegmentedControl(
                                options = Messages4Settings.FORWARD_KEEP_CHOICES,
                                selected = own.forwardKeepMinutes,
                                onSelect = { m -> onUpdate.m4 { it.copy(forwardKeepMinutes = m) } },
                                optionLabel = { minutes.getValue(it) },
                                modifier = Modifier.fillMaxWidth(),
                            )
                        }
                        if (stats != null && (stats.sent + stats.expired + stats.overflowed + stats.waiting) > 0) {
                            Divider()
                            M4Note(stringResource(Res.string.m4ui_forward_stats, stats.sent, stats.waiting, stats.expired, stats.overflowed))
                        }
                    }
                }

                // ---- [R3-32-4] Watch rules ----
                LunaGroup(stringResource(Res.string.m4ui_section_watch)) {
                    M4Note(stringResource(Res.string.m4ui_watch_note))
                    if (PhoneTool.Watch.id !in tools) M4Note(stringResource(Res.string.m4ui_tool_off, stringResource(Res.string.m4ui_tool_watch)))
                    SwitchRow(
                        title = stringResource(Res.string.m4ui_watch_tell),
                        detail = stringResource(Res.string.m4ui_watch_tell_detail),
                        checked = own.watchTellAgent,
                        onCheckedChange = { on -> onUpdate.m4 { it.copy(watchTellAgent = on) } },
                        icon = Lucide.Radar,
                    )
                    if (PhoneTool.Watch.id in tools && phone != null && phone.missing(Messages4Need.ReceiveSms)) {
                        Divider()
                        ActionRow(stringResource(Res.string.m4ui_watch_allow_sms), Lucide.ShieldCheck) { phone.request(Messages4Need.ReceiveSms) }
                    }
                    rules.forEach { rule ->
                        Divider()
                        M4RuleRow(rule, onRemove = { onRemoveRule(rule.id) })
                    }
                }

                // ---- [161] Texts ----
                LunaGroup(stringResource(Res.string.m4ui_section_texts)) {
                    M4Note(stringResource(Res.string.m4ui_texts_note))
                    val days = Messages4Settings.SMS_DAY_CHOICES.associateWith { stringResource(Res.string.m4ui_days, it) }
                    Field(stringResource(Res.string.m4ui_sms_days), stringResource(Res.string.m4ui_sms_days_detail)) {
                        SegmentedControl(
                            options = Messages4Settings.SMS_DAY_CHOICES,
                            selected = own.smsDays,
                            onSelect = { d -> onUpdate.m4 { it.copy(smsDays = d) } },
                            optionLabel = { days.getValue(it) },
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                    Divider()
                    val off = stringResource(Res.string.m4ui_off)
                    val keep = Messages4Settings.SMS_KEEP_CHOICES.associateWith { if (it == 0) off else stringResource(Res.string.m4ui_days, it) }
                    Field(stringResource(Res.string.m4ui_sms_keep), stringResource(Res.string.m4ui_sms_keep_detail)) {
                        SegmentedControl(
                            options = Messages4Settings.SMS_KEEP_CHOICES,
                            selected = own.smsKeepDays,
                            onSelect = { d -> onUpdate.m4 { it.copy(smsKeepDays = d) } },
                            optionLabel = { keep.getValue(it) },
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                    Divider()
                    val limits = Messages4Settings.SMS_LIMIT_CHOICES.associateWith { it.toString() }
                    Field(stringResource(Res.string.m4ui_sms_limit), stringResource(Res.string.m4ui_sms_limit_detail)) {
                        SegmentedControl(
                            options = Messages4Settings.SMS_LIMIT_CHOICES,
                            selected = own.smsDailyLimit,
                            onSelect = { n -> onUpdate.m4 { it.copy(smsDailyLimit = n) } },
                            optionLabel = { limits.getValue(it) },
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                    Divider()
                    M4Note(stringResource(Res.string.m4ui_android_note))
                }

                // ---- [R3-33-7] Text Hermes from your number ----
                LunaGroup(stringResource(Res.string.m4ui_section_relay)) {
                    SwitchRow(
                        title = stringResource(Res.string.m4ui_relay),
                        detail = stringResource(Res.string.m4ui_relay_detail),
                        checked = own.relay,
                        onCheckedChange = { on ->
                            onUpdate.m4 { it.copy(relay = on) }
                            // Asked for only now, when the user chose it.
                            if (on && phone != null) {
                                if (phone.missing(Messages4Need.ReceiveSms)) phone.request(Messages4Need.ReceiveSms)
                                else if (phone.missing(Messages4Need.SendSms)) phone.request(Messages4Need.SendSms)
                            }
                        },
                        icon = Lucide.MessageSquareText,
                    )
                    if (own.relay) {
                        Divider()
                        M4Warning(stringResource(Res.string.m4ui_relay_spoof))
                        Divider()
                        M4NumberField(own.relayNumber) { number -> onUpdate.m4 { it.copy(relayNumber = number) } }
                        if (own.relayNumber.isNotBlank() && !Messages4Numbers.valid(own.relayNumber)) M4Note(stringResource(Res.string.m4ui_relay_number_bad))
                        Divider()
                        SwitchRow(
                            title = stringResource(Res.string.m4ui_relay_ask),
                            detail = stringResource(Res.string.m4ui_relay_ask_detail),
                            checked = own.relayAskFirst,
                            onCheckedChange = { on -> onUpdate.m4 { it.copy(relayAskFirst = on) } },
                        )
                        if (phone != null) {
                            for (need in listOf(Messages4Need.ReceiveSms, Messages4Need.SendSms)) {
                                if (!phone.missing(need)) continue
                                Divider()
                                ActionRow(
                                    stringResource(if (need == Messages4Need.ReceiveSms) Res.string.m4ui_allow_receive else Res.string.m4ui_allow_send),
                                    Lucide.ShieldCheck,
                                ) { phone.request(need) }
                            }
                        }
                    }
                }
                Text(
                    stringResource(Res.string.m4ui_footer),
                    style = Theme[typography][bodySmall],
                    color = Theme[colors][textTertiary],
                    modifier = Modifier.padding(horizontal = 6.dp),
                )
            }
        }
    }
}

@Composable
private fun M4Note(said: String) {
    Text(
        said,
        style = Theme[typography][bodySmall],
        color = Theme[colors][textSecondary],
        modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 12.dp),
    )
}

/** A caution the user should read before going on: the design system's warning colours, an icon, the words in full. */
@Composable
private fun M4Warning(said: String) {
    val shape = RoundedCornerShape(Theme[radii][radiusMedium])
    Row(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 10.dp)
            .clip(shape)
            .background(Theme[colors][warningSoft], shape)
            .border(1.dp, Theme[colors][warning].fade(0.35f), shape)
            .padding(horizontal = 12.dp, vertical = 10.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        UnstyledIcon(Lucide.TriangleAlert, contentDescription = null, tint = Theme[colors][warning], modifier = Modifier.padding(top = 1.dp).size(18.dp))
        Text(said, style = Theme[typography][bodySmall], color = Theme[colors][text], modifier = Modifier.weight(1f))
    }
}

/** One watch rule, with Remove. */
@Composable
private fun M4RuleRow(rule: WatchRule, onRemove: () -> Unit) {
    val icon = when (rule.kind) {
        WatchRule.Kind.BatteryBelow -> Lucide.BatteryWarning
        WatchRule.Kind.Notification -> Lucide.BellRing
        WatchRule.Kind.Sms -> Lucide.MessageSquareText
    }
    Row(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
        IconTile(icon)
        Column(Modifier.weight(1f)) {
            Text(rule.describe(), style = Theme[typography][body], color = Theme[colors][text])
            val detail = listOfNotNull(
                rule.chatTitle?.takeIf { rule.tellAgent }?.let { stringResource(Res.string.m4ui_rule_tells, it) },
                rule.fireCount.takeIf { it > 0 }?.let { stringResource(Res.string.m4ui_rule_fired, it) },
            ).joinToString(" · ")
            if (detail.isNotEmpty()) Text(detail, style = Theme[typography][bodySmall], color = Theme[colors][textTertiary])
        }
        Button(stringResource(Res.string.m4ui_rule_remove), onClick = onRemove, variant = ButtonVariant.Ghost, size = ButtonSize.Small, leadingIcon = Lucide.Trash2)
    }
}

/** A list of apps to pick, folded under a row that says how many are picked. */
@Composable
private fun M4AppPicker(title: String, icon: ImageVector, chosen: Set<String>, phone: Messages4Phone?, onToggle: (String, Boolean) -> Unit) {
    if (!settingShown(title)) return
    var open by remember { mutableStateOf(false) }
    Row(
        Modifier.fillMaxWidth().clickable { open = !open }.padding(horizontal = 14.dp, vertical = 13.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        IconTile(icon)
        Column(Modifier.weight(1f)) {
            Text(title, style = Theme[typography][body], color = Theme[colors][text])
            Text(stringResource(Res.string.m4ui_apps_count, chosen.size), style = Theme[typography][bodySmall], color = Theme[colors][textTertiary])
        }
        UnstyledIcon(if (open) Lucide.ChevronUp else Lucide.ChevronDown, contentDescription = null, tint = Theme[colors][textTertiary], modifier = Modifier.size(16.dp))
    }
    if (!open) return
    val apps by produceState(chosen.map { it to it }, phone) { value = phone?.apps() ?: chosen.map { it to it } }
    // The ones picked first, then the rest by name.
    apps.sortedBy { (id, _) -> id !in chosen }.forEach { (id, label) ->
        Divider()
        SwitchRow(title = label, detail = null, checked = id in chosen, onCheckedChange = { on -> onToggle(id, on) })
    }
}

/** The user's own words that keep a notification from Hermes, comma-separated, saved a moment after typing stops. */
@OptIn(FlowPreview::class)
@Composable
private fun M4WordsField(saved: List<String>, onSave: (List<String>) -> Unit) {
    val title = stringResource(Res.string.m4ui_block_words)
    if (!settingShown(title)) return
    val state = rememberTextFieldState(saved.joinToString(", "))
    val current by rememberUpdatedState(saved)
    val save by rememberUpdatedState(onSave)
    LaunchedEffect(state) {
        snapshotFlow { state.text.toString() }.distinctUntilChanged().debounce(600).collect { typed ->
            val words = typed.split(',', '\n', '，').map { it.trim() }.filter { it.isNotEmpty() }.distinct()
            if (words != current) save(words)
        }
    }
    Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(title, style = Theme[typography][body], color = Theme[colors][text])
        Text(stringResource(Res.string.m4ui_block_words_detail), style = Theme[typography][bodySmall], color = Theme[colors][textTertiary])
        TextField(state, Modifier.fillMaxWidth(), placeholder = stringResource(Res.string.m4ui_block_words_hint))
    }
}

/** The trusted number, saved a moment after typing stops. */
@OptIn(FlowPreview::class)
@Composable
private fun M4NumberField(saved: String, onSave: (String) -> Unit) {
    val title = stringResource(Res.string.m4ui_relay_number)
    if (!settingShown(title)) return
    val state = rememberTextFieldState(saved)
    val current by rememberUpdatedState(saved)
    val save by rememberUpdatedState(onSave)
    LaunchedEffect(state) {
        snapshotFlow { state.text.toString().trim() }.distinctUntilChanged().debounce(600).collect { typed -> if (typed != current) save(typed) }
    }
    Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(title, style = Theme[typography][body], color = Theme[colors][text])
        Text(stringResource(Res.string.m4ui_relay_number_detail), style = Theme[typography][bodySmall], color = Theme[colors][textTertiary])
        TextField(state, Modifier.fillMaxWidth(), placeholder = "+44 7700 900000")
    }
}

// ---- The round-4 tools on the Phone tools page (PhoneTools3Settings.kt calls these with one line each) ----

internal fun messages4TitleRes(tool: PhoneTool): StringResource? = when (tool) {
    PhoneTool.Messages -> Res.string.m4ui_tool_messages
    PhoneTool.Notifications -> Res.string.m4ui_tool_notices
    PhoneTool.Watch -> Res.string.m4ui_tool_watch
    PhoneTool.OtpReveal -> Res.string.m4ui_tool_reveal
    else -> null
}

internal fun messages4DetailRes(tool: PhoneTool): StringResource? = when (tool) {
    PhoneTool.Messages -> Res.string.m4ui_tool_messages_detail
    PhoneTool.Notifications -> Res.string.m4ui_tool_notices_detail
    PhoneTool.Watch -> Res.string.m4ui_tool_watch_detail
    PhoneTool.OtpReveal -> Res.string.m4ui_tool_reveal_detail
    else -> null
}

internal fun messages4Icon(tool: PhoneTool): ImageVector? = when (tool) {
    PhoneTool.Messages -> Lucide.MessageSquareText
    PhoneTool.Notifications -> Lucide.Bell
    PhoneTool.Watch -> Lucide.Radar
    PhoneTool.OtpReveal -> Lucide.KeyRound
    else -> null
}

/** The approval switch's words for the round-4 tools that read something and ask first. */
internal fun messages4ApprovalTitle(tool: PhoneTool): StringResource? = when (tool) {
    PhoneTool.Messages -> Res.string.m4ui_approval_messages
    PhoneTool.Notifications -> Res.string.m4ui_approval_notices
    PhoneTool.Watch -> Res.string.m4ui_approval_watch
    else -> null
}

/** Under a round-4 tool's switch, once on: the way to the page where its reach is chosen. */
@Composable
internal fun Messages4ToolRows(tool: PhoneTool) {
    if (messages4TitleRes(tool) == null) return
    Divider()
    ActionRow(stringResource(Res.string.m4ui_tool_choose), Lucide.SlidersHorizontal) { Messages4Nav.open = true }
}

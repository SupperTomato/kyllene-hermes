@file:OptIn(kotlinx.coroutines.FlowPreview::class)

package dev.hermeskotlin.ui.settings

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.background
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.composables.icons.lucide.Check
import com.composables.icons.lucide.ChevronRight
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.MessageSquarePlus
import com.composables.icons.lucide.MessagesSquare
import com.composables.icons.lucide.Sparkles
import com.composeunstyled.Text
import com.composeunstyled.UnstyledIcon
import com.composeunstyled.theme.Theme
import dev.hermeskotlin.core.bots.ASSISTANT_OPTIONAL_TOOLSET
import dev.hermeskotlin.core.bots.ASSISTANT_PROFILE
import dev.hermeskotlin.core.bots.ASSISTANT_TITLE
import dev.hermeskotlin.core.bots.ASSISTANT_TOOLSETS
import dev.hermeskotlin.core.bots.Bot
import dev.hermeskotlin.core.bots.BotDraft
import dev.hermeskotlin.core.bots.BotsApi
import dev.hermeskotlin.core.gateway.SavedGateway
import dev.hermeskotlin.core.network.ApiResult
import dev.hermeskotlin.core.network.errorMessage
import dev.hermeskotlin.core.profiles.Profile
import dev.hermeskotlin.core.profiles.ProfilesApi
import dev.hermeskotlin.core.sessions.SessionSummary
import dev.hermeskotlin.core.settings.AppSettings
import dev.hermeskotlin.core.settings.AssistantLaunch
import dev.hermeskotlin.core.settings.CallTarget
import dev.hermeskotlin.core.settings.WAKE_PHRASES_DEFAULT
import dev.hermeskotlin.designsystem.accent
import dev.hermeskotlin.designsystem.accentSoft
import dev.hermeskotlin.designsystem.accentText
import dev.hermeskotlin.designsystem.body
import dev.hermeskotlin.designsystem.bodySmall
import dev.hermeskotlin.designsystem.colors
import dev.hermeskotlin.designsystem.components.BottomSheet
import dev.hermeskotlin.designsystem.components.Button
import dev.hermeskotlin.designsystem.components.ButtonVariant
import dev.hermeskotlin.designsystem.components.SegmentedControl
import dev.hermeskotlin.designsystem.components.Spinner
import dev.hermeskotlin.designsystem.components.Surface
import dev.hermeskotlin.designsystem.components.TextField
import dev.hermeskotlin.designsystem.danger
import dev.hermeskotlin.designsystem.radii
import dev.hermeskotlin.designsystem.radiusLarge
import dev.hermeskotlin.designsystem.radiusSmall
import dev.hermeskotlin.designsystem.surface
import dev.hermeskotlin.designsystem.text
import dev.hermeskotlin.designsystem.textSecondary
import dev.hermeskotlin.designsystem.textTertiary
import dev.hermeskotlin.designsystem.title
import dev.hermeskotlin.designsystem.typography
import dev.hermeskotlin.ui.bots.BotAvatar
import dev.hermeskotlin.ui.bots.BotFaces
import dev.hermeskotlin.ui.isDesktop
import dev.hermeskotlin.ui.resources.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.stringResource
import org.koin.compose.koinInject

/**
 * Settings › Voice rows for the ways into the app by voice (phone only): what the phone's assistant gesture opens, and
 * [chat], the chat the assistant answers in ([AssistantEntryChatSetting], drawn by the screen that has the gateway).
 * Each row ends with its own divider, so the section's next row follows as before.
 */
@Composable
internal fun AssistantEntrySettingsRows(
    settings: AppSettings,
    gatewayUrl: String,
    onUpdate: ((AppSettings) -> AppSettings) -> Unit,
    chat: @Composable () -> Unit = {},
    /** False where the wake phrase has a page of its own (Settings › Voice › Wake phrase draws [WakePhraseRows]). */
    wakeRows: Boolean = true,
) {
    if (isDesktop) return
    Field(
        stringResource(Res.string.settings_assistant_launch),
        detail = when (settings.assistantLaunch) {
            AssistantLaunch.Panel -> stringResource(Res.string.settings_assistant_launch_panel)
            AssistantLaunch.VoiceChat -> stringResource(Res.string.settings_assistant_launch_voice)
        },
    ) {
        // The control takes its labels as a plain lambda, so the words are resolved first.
        val labels = AssistantLaunch.entries.associateWith { assistantLaunchLabel(it) }
        SegmentedControl(
            options = AssistantLaunch.entries,
            selected = settings.assistantLaunch,
            onSelect = { mode -> onUpdate { it.copy(assistantLaunch = mode) } },
            optionLabel = { labels.getValue(it) },
        )
    }
    Divider()
    chat()
    if (wakeRows) WakePhraseRows(settings, onUpdate)
    SwitchRow(
        title = stringResource(Res.string.port_ae_later_replies),
        detail = stringResource(Res.string.port_ae_later_replies_detail),
        checked = settings.readLaterRepliesAloud,
        onCheckedChange = { on -> onUpdate { it.copy(readLaterRepliesAloud = on) } },
    )
    Divider()
}

/** The wake phrase: on or off, its phrases, and listening in the background too. */
@Composable
internal fun WakePhraseRows(settings: AppSettings, onUpdate: ((AppSettings) -> AppSettings) -> Unit) {
    if (isDesktop) return
    SwitchRow(
        title = stringResource(Res.string.port_ae_wake),
        detail = stringResource(Res.string.port_ae_wake_detail),
        checked = settings.wakePhrase,
        onCheckedChange = { on -> onUpdate { it.copy(wakePhrase = on) } },
    )
    Divider()
    if (!settings.wakePhrase) return
    val phrases = rememberTextFieldState(settings.wakePhrases)
    val saved by rememberUpdatedState(settings.wakePhrases)
    LaunchedEffect(phrases) {
        // Saved as typed, once typing rests; what's heard is read from it as phrases.
        snapshotFlow { phrases.text.toString() }.distinctUntilChanged().debounce(SEARCH_SETTLE_MS).collect { typed ->
            if (typed != saved) onUpdate { it.copy(wakePhrases = typed) }
        }
    }
    Field(stringResource(Res.string.port_ae_wake_phrases), detail = stringResource(Res.string.port_ae_wake_phrases_detail)) {
        TextField(phrases, Modifier.fillMaxWidth(), placeholder = WAKE_PHRASES_DEFAULT)
    }
    Divider()
    SwitchRow(
        title = stringResource(Res.string.port_ae_wake_standby),
        detail = stringResource(Res.string.port_ae_wake_standby_detail),
        checked = settings.wakeStandby,
        onCheckedChange = { on -> onUpdate { it.copy(wakeStandby = on) } },
    )
    Divider()
    // Teaching it how the phrase is said, the resume phrase, while charging (WakeListening3WakeRows.kt).
    WakeListening3WakeRows(settings, onUpdate)
}

@Composable
private fun assistantLaunchLabel(mode: AssistantLaunch): String = stringResource(
    when (mode) {
        AssistantLaunch.Panel -> Res.string.settings_assistant_mode_panel
        AssistantLaunch.VoiceChat -> Res.string.settings_assistant_mode_voice
    },
)

/**
 * The Digital assistant chat row and its picker: a new chat each time (as the profile Kyllene is on), a chat that
 * opens every time (found by its title or words in it), a bot, or a voice assistant bot set up here. Kept per gateway
 * ([AppSettings.assistantTargets]).
 */
@Composable
internal fun AssistantEntryChatSetting(
    gateway: SavedGateway,
    settings: AppSettings,
    viewModel: SettingsViewModel,
    faces: BotFaces,
) {
    if (isDesktop) return
    var open by remember { mutableStateOf(false) }
    var setup by remember { mutableStateOf(false) }
    val target = settings.assistantTargets[gateway.url]?.takeIf { it.valid }
    val bot = target?.profile?.let { name -> faces.bots.firstOrNull { it.name == name } ?: Bot(name = name, displayName = target.label) }
    val title = stringResource(Res.string.port_ae_assistant_chat)
    val label = when {
        bot != null -> bot.label
        target?.sessionId != null -> target.label
        else -> stringResource(Res.string.port_ae_assistant_chat_new)
    }
    val detail = stringResource(Res.string.port_ae_assistant_chat_detail)
    if (settingShown(title, label, detail)) {
        Row(
            Modifier.fillMaxWidth().clickable(role = Role.Button) { open = true }.padding(horizontal = 14.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (bot != null) BotAvatar(bot, faces.picture(bot), size = 32.dp)
            else Box(Modifier.size(32.dp).background(Theme[colors][accent], RoundedCornerShape(Theme[radii][radiusSmall])), contentAlignment = Alignment.Center) {
                UnstyledIcon(Lucide.Sparkles, contentDescription = null, tint = Color.White, modifier = Modifier.size(18.dp))
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(title, style = Theme[typography][body], color = Theme[colors][text], maxLines = 2, overflow = TextOverflow.Ellipsis)
                Text(label, style = Theme[typography][bodySmall], color = Theme[colors][textSecondary], maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(detail, style = Theme[typography][bodySmall], color = Theme[colors][textTertiary])
            }
            UnstyledIcon(Lucide.ChevronRight, contentDescription = null, tint = Theme[colors][textTertiary], modifier = Modifier.size(16.dp))
        }
        Divider()
    }
    val choose: (CallTarget) -> Unit = { picked -> viewModel.update { it.copy(assistantTargets = it.assistantTargets + (gateway.url to picked)) } }
    if (open) AssistantTargetPicker(gateway, target, viewModel, faces, onDismiss = { open = false }, onSetUp = { open = false; setup = true }) {
        choose(it)
        open = false
    }
    if (setup) AssistantSetupSheet(gateway, onDismiss = { setup = false }) { profile ->
        choose(CallTarget(profile = profile, label = ASSISTANT_TITLE))
        setup = false
    }
}

/** What the picker shows: its start, the chats, or the bots. */
private enum class PickerPage { Start, Chats, Bots }

@Composable
private fun AssistantTargetPicker(
    gateway: SavedGateway,
    selected: CallTarget?,
    viewModel: SettingsViewModel,
    faces: BotFaces,
    onDismiss: () -> Unit,
    onSetUp: () -> Unit,
    onSelect: (CallTarget) -> Unit,
) {
    var page by remember(gateway.url) { mutableStateOf(PickerPage.Start) }
    var profiles by remember { mutableStateOf<List<Profile>>(emptyList()) }
    var chats by remember { mutableStateOf<List<SessionSummary>>(emptyList()) }
    var loading by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var retry by remember { mutableStateOf(0) }
    val query = rememberTextFieldState()
    var searched by remember { mutableStateOf("") }
    LaunchedEffect(query) {
        // Typing settles before the gateway is asked.
        snapshotFlow { query.text.toString().trim() }.distinctUntilChanged().debounce(SEARCH_SETTLE_MS).collect { searched = it }
    }
    LaunchedEffect(gateway.url, page, searched, retry) {
        if (page == PickerPage.Start) return@LaunchedEffect
        loading = true
        error = null
        if (page == PickerPage.Bots) {
            val result = viewModel.callProfiles(gateway)
            if (result is ApiResult.Success) profiles = result.value.profiles else error = result.errorMessage
        } else {
            val result = viewModel.assistantChats(gateway, searched)
            if (result is ApiResult.Success) chats = result.value else error = result.errorMessage
        }
        loading = false
    }
    BottomSheet(visible = true, onDismiss = onDismiss) {
        Column(
            Modifier.heightIn(max = 560.dp).verticalScroll(rememberScrollState()).padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(stringResource(Res.string.port_ae_assistant_chat), modifier = Modifier.weight(1f), style = Theme[typography][title], color = Theme[colors][text])
                if (page != PickerPage.Start) Button(stringResource(Res.string.common_back), variant = ButtonVariant.Ghost, onClick = { page = PickerPage.Start })
            }
            when {
                page == PickerPage.Start -> {
                    AssistantTargetCard(stringResource(Res.string.port_ae_assistant_chat_new), stringResource(Res.string.port_ae_assistant_chat_new_detail), selected == null || (selected.profile == null && selected.sessionId == null), { onSelect(CallTarget()) }) {
                        UnstyledIcon(Lucide.MessageSquarePlus, contentDescription = null, tint = Theme[colors][accentText], modifier = Modifier.size(32.dp))
                    }
                    AssistantTargetCard(stringResource(Res.string.call_target_existing), stringResource(Res.string.port_ae_assistant_chat_existing_detail), selected?.sessionId != null, { page = PickerPage.Chats }) {
                        UnstyledIcon(Lucide.MessagesSquare, contentDescription = null, tint = Theme[colors][accentText], modifier = Modifier.size(32.dp))
                    }
                    AssistantTargetCard(stringResource(Res.string.call_target_bot), stringResource(Res.string.port_ae_assistant_chat_bot_detail), selected?.profile != null, { page = PickerPage.Bots }) {
                        BotAvatar(Bot(name = Bot.DEFAULT), null, size = 40.dp)
                    }
                    AssistantTargetCard(stringResource(Res.string.port_ae_setup_title), stringResource(Res.string.port_ae_setup_card_detail), false, onSetUp) {
                        UnstyledIcon(Lucide.Sparkles, contentDescription = null, tint = Theme[colors][accentText], modifier = Modifier.size(32.dp))
                    }
                }
                else -> {
                    if (page == PickerPage.Chats) {
                        TextField(query, Modifier.fillMaxWidth(), placeholder = stringResource(Res.string.port_ae_search_chats), clearable = true)
                    }
                    when {
                        loading -> Spinner()
                        error != null -> {
                            Text(error.orEmpty(), color = Theme[colors][text])
                            Button(stringResource(Res.string.call_target_try_again), onClick = { retry++ })
                        }
                        page == PickerPage.Bots -> {
                            if (profiles.isEmpty()) Text(stringResource(Res.string.call_target_no_bots), color = Theme[colors][text])
                            profiles.forEach { profile ->
                                val bot = faces.bots.firstOrNull { it.name == profile.name } ?: Bot(
                                    name = profile.name,
                                    displayName = if (profile.isDefault) profile.displayName else profile.label,
                                )
                                AssistantTargetCard(bot.label, null, selected?.profile == bot.name, { onSelect(CallTarget(profile = bot.name, label = bot.label)) }) {
                                    BotAvatar(bot, faces.picture(bot), size = 40.dp)
                                }
                            }
                        }
                        else -> {
                            if (chats.isEmpty()) Text(stringResource(Res.string.call_target_no_sessions), color = Theme[colors][text])
                            chats.forEach { chat ->
                                AssistantTargetCard(chat.displayTitle, chat.preview?.takeIf { it.isNotBlank() } ?: stringResource(Res.string.call_target_continue), selected?.sessionId == chat.id, {
                                    onSelect(CallTarget(sessionId = chat.id, label = chat.displayTitle))
                                }) { UnstyledIcon(Lucide.MessagesSquare, contentDescription = null, tint = Theme[colors][textSecondary], modifier = Modifier.size(32.dp)) }
                            }
                        }
                    }
                }
            }
        }
    }
}

/** Herald's bot-card look, as the Call Hermes picker draws it; the whole row is selectable. */
@Composable
private fun AssistantTargetCard(heading: String, detail: String?, selected: Boolean, onClick: () -> Unit, leading: @Composable () -> Unit) {
    val shape = RoundedCornerShape(Theme[radii][radiusLarge])
    Surface(
        Modifier.fillMaxWidth().clip(shape).selectable(selected = selected, role = Role.RadioButton, onClick = onClick),
        color = Theme[colors][if (selected) accentSoft else surface],
    ) {
        Row(Modifier.fillMaxWidth().padding(16.dp), horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically) {
            leading()
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(heading, style = Theme[typography][body], fontWeight = FontWeight.SemiBold, color = Theme[colors][text], maxLines = 2, overflow = TextOverflow.Ellipsis)
                if (detail != null) Text(detail, style = Theme[typography][bodySmall], color = Theme[colors][textSecondary], maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
            if (selected) UnstyledIcon(Lucide.Check, contentDescription = stringResource(Res.string.call_target_selected), tint = Theme[colors][accentText], modifier = Modifier.size(20.dp))
        }
    }
}

/**
 * Makes a voice assistant bot on the gateway: a short spoken-prose SOUL, only the toolsets switched on (pinned, so a
 * lock-screen question can't reach the terminal or files), the default's model. [onMade] gets its profile name, which
 * the caller makes the assistant's. A bot left half made (its tools not saved) is deleted again.
 */
@Composable
private fun AssistantSetupSheet(gateway: SavedGateway, onDismiss: () -> Unit, onMade: (String) -> Unit) {
    val bots = koinInject<BotsApi>()
    val profilesApi = koinInject<ProfilesApi>()
    val scope = rememberCoroutineScope()
    val name = rememberTextFieldState(ASSISTANT_PROFILE)
    var toolsets by remember { mutableStateOf(ASSISTANT_TOOLSETS.toSet()) }
    var taken by remember { mutableStateOf(emptySet<String>()) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(Unit) {
        taken = runCatching { bots.roster().bots.map { it.name }.toSet() }.getOrDefault(emptySet())
    }
    val problem = BotDraft(profile = name.text.toString().trim()).problem(taken)
    val labels = assistantToolsetLabels()
    BottomSheet(visible = true, onDismiss = { if (!busy) onDismiss() }) {
        Column(
            Modifier.heightIn(max = 620.dp).verticalScroll(rememberScrollState()).padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Text(stringResource(Res.string.port_ae_setup_title), style = Theme[typography][title], color = Theme[colors][text])
            Text(stringResource(Res.string.port_ae_setup_detail), style = Theme[typography][bodySmall], color = Theme[colors][textTertiary])
            TextField(
                state = name,
                modifier = Modifier.fillMaxWidth(),
                label = stringResource(Res.string.port_ae_setup_name),
                error = problem?.takeIf { name.text.isNotEmpty() },
                enabled = !busy,
            )
            Text(stringResource(Res.string.port_ae_setup_tools), style = Theme[typography][body], color = Theme[colors][text])
            (ASSISTANT_TOOLSETS + ASSISTANT_OPTIONAL_TOOLSET).forEach { id ->
                SwitchRow(
                    title = labels[id] ?: id,
                    detail = null,
                    checked = id in toolsets,
                    enabled = !busy,
                    onCheckedChange = { on -> toolsets = if (on) toolsets + id else toolsets - id },
                )
            }
            // An empty pin would give the bot every tool, so no tools isn't offered.
            if (toolsets.isEmpty()) Text(stringResource(Res.string.port_ae_setup_tools_required), style = Theme[typography][bodySmall], color = Theme[colors][danger])
            error?.let { Text(it, style = Theme[typography][bodySmall], color = Theme[colors][danger]) }
            Button(
                text = stringResource(Res.string.port_ae_setup_make),
                onClick = {
                    val profile = name.text.toString().trim()
                    busy = true
                    error = null
                    scope.launch {
                        try {
                            bots.createAssistant(profile, toolsets) { profilesApi.delete(gateway.gatewayUrl, it) }
                            onMade(profile)
                        } catch (e: CancellationException) {
                            throw e
                        } catch (e: Exception) {
                            error = e.message ?: e::class.simpleName
                        } finally {
                            busy = false
                        }
                    }
                },
                modifier = Modifier.fillMaxWidth(),
                enabled = problem == null && !busy && toolsets.isNotEmpty(),
                loading = busy,
            )
        }
    }
}

/** What each toolset is called in setup. */
@Composable
private fun assistantToolsetLabels(): Map<String, String> = mapOf(
    "web" to stringResource(Res.string.port_ae_tool_web),
    "memory" to stringResource(Res.string.port_ae_tool_memory),
    "session_search" to stringResource(Res.string.port_ae_tool_session_search),
    "todo" to stringResource(Res.string.port_ae_tool_todo),
    "clarify" to stringResource(Res.string.port_ae_tool_clarify),
    "skills" to stringResource(Res.string.port_ae_tool_skills),
    "vision" to stringResource(Res.string.port_ae_tool_vision),
    ASSISTANT_OPTIONAL_TOOLSET to stringResource(Res.string.port_ae_tool_cronjob),
)

/** How long typing in the chat search rests before the gateway is asked. */
private const val SEARCH_SETTLE_MS = 300L

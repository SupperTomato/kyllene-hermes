package dev.hermeskotlin.ui.composer3

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.text.input.clearText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.composables.icons.lucide.Binoculars
import com.composables.icons.lucide.BookMarked
import com.composables.icons.lucide.BookmarkPlus
import com.composables.icons.lucide.Bot
import com.composables.icons.lucide.CalendarPlus
import com.composables.icons.lucide.ChevronDown
import com.composables.icons.lucide.ChevronUp
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.MessageSquare
import com.composables.icons.lucide.MessageSquarePlus
import com.composables.icons.lucide.Pencil
import com.composables.icons.lucide.Plus
import com.composables.icons.lucide.RotateCcw
import com.composables.icons.lucide.Search
import com.composables.icons.lucide.Send
import com.composeunstyled.Text
import com.composeunstyled.UnstyledIcon
import com.composeunstyled.theme.Theme
import dev.hermeskotlin.core.chat.ChatMessage
import dev.hermeskotlin.core.composer3.COMPOSER3_EMOJI
import dev.hermeskotlin.core.composer3.Composer3ChatDisplay
import dev.hermeskotlin.core.composer3.Composer3EmojiGroup
import dev.hermeskotlin.core.composer3.Composer3Mode
import dev.hermeskotlin.core.composer3.Composer3SavedPrompt
import dev.hermeskotlin.core.composer3.Composer3SchedulePhrases
import dev.hermeskotlin.core.composer3.composer3EmojiSearch
import dev.hermeskotlin.core.composer3.composer3ForwardText
import dev.hermeskotlin.core.composer3.composer3HasOutline
import dev.hermeskotlin.core.composer3.composer3Outline
import dev.hermeskotlin.core.composer3.displayFor
import dev.hermeskotlin.core.composer3.filtered
import dev.hermeskotlin.core.composer3.gatewaySchedule
import dev.hermeskotlin.core.composer3.matching
import dev.hermeskotlin.core.composer3.withBuiltInsRestored
import dev.hermeskotlin.core.composer3.withPrompt
import dev.hermeskotlin.core.composer3.withPromptMoved
import dev.hermeskotlin.core.composer3.withoutPrompt
import dev.hermeskotlin.core.network.ApiResult
import dev.hermeskotlin.core.sessions.SessionSummary
import dev.hermeskotlin.designsystem.accent
import dev.hermeskotlin.designsystem.accentSoft
import dev.hermeskotlin.designsystem.body
import dev.hermeskotlin.designsystem.bodySmall
import dev.hermeskotlin.designsystem.caption
import dev.hermeskotlin.designsystem.colors
import dev.hermeskotlin.designsystem.components.BottomSheet
import dev.hermeskotlin.designsystem.components.Button
import dev.hermeskotlin.designsystem.components.ButtonSize
import dev.hermeskotlin.designsystem.components.ButtonVariant
import dev.hermeskotlin.designsystem.components.Chip
import dev.hermeskotlin.designsystem.components.Dialog
import dev.hermeskotlin.designsystem.components.IconButton
import dev.hermeskotlin.designsystem.components.SegmentedControl
import dev.hermeskotlin.designsystem.components.SheetAction
import dev.hermeskotlin.designsystem.components.SheetHeader
import dev.hermeskotlin.designsystem.components.Switch
import dev.hermeskotlin.designsystem.components.TextField
import dev.hermeskotlin.designsystem.danger
import dev.hermeskotlin.designsystem.label
import dev.hermeskotlin.designsystem.stroke
import dev.hermeskotlin.designsystem.surface2
import dev.hermeskotlin.designsystem.text
import dev.hermeskotlin.designsystem.textSecondary
import dev.hermeskotlin.designsystem.textTertiary
import dev.hermeskotlin.designsystem.typography
import dev.hermeskotlin.ui.LocalAppSettings
import dev.hermeskotlin.ui.bots.LocalBotFaces
import dev.hermeskotlin.ui.resources.*
import kotlinx.coroutines.delay
import org.jetbrains.compose.resources.stringResource
import kotlin.random.Random

/** Every sheet composer3 opens over the chat. Drawn once by the chat screen. */
@Composable
fun Composer3Sheets(chat: Composer3Chat) {
    ToolsSheet(chat)
    PromptsSheet(chat)
    ScheduleSheet(chat)
    WatchSheet(chat)
    OutlineSheet(chat)
    DisplaySheet(chat)
    EmojiSheet(chat)
    ForwardSheet(chat)
}

// --- The composer's tools: the mode, saved prompts, Schedule this, Watch. ---

@Composable
private fun ToolsSheet(chat: Composer3Chat) {
    val mode = chat.mode()
    val typed = chat.actions.composer.text.toString().trim()
    val labels = Composer3Mode.entries.associateWith { modeLabel(it) }
    BottomSheet(visible = chat.toolsOpen, onDismiss = { chat.toolsOpen = false }) {
        SheetHeader(stringResource(Res.string.composer3_tools))
        Column(Modifier.padding(horizontal = 18.dp).padding(bottom = 8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(stringResource(Res.string.composer3_mode_title), style = Theme[typography][label], color = Theme[colors][textSecondary])
            SegmentedControl(Composer3Mode.entries, mode, onSelect = chat::setMode, optionLabel = { labels.getValue(it) })
            Text(
                stringResource(
                    when (mode) {
                        Composer3Mode.Agent -> Res.string.composer3_mode_agent_detail
                        Composer3Mode.Plan -> Res.string.composer3_mode_plan_detail
                        Composer3Mode.Ask -> Res.string.composer3_mode_ask_detail
                    },
                ),
                style = Theme[typography][caption],
                color = Theme[colors][textTertiary],
            )
        }
        SheetAction(stringResource(Res.string.composer3_prompts_title), Lucide.BookMarked, {
            chat.toolsOpen = false
            chat.promptsOpen = true
        })
        if (typed.isNotEmpty()) {
            SheetAction(stringResource(Res.string.composer3_prompt_save_draft), Lucide.BookmarkPlus, {
                chat.toolsOpen = false
                chat.promptsOpen = true
                chat.promptEdit.editing = Composer3SavedPrompt(newPromptId(), typed.lineSequence().first().take(40), typed)
            })
        }
        if (chat.jobs != null) {
            SheetAction(stringResource(Res.string.composer3_schedule_this), Lucide.CalendarPlus, {
                chat.toolsOpen = false
                chat.schedule = scheduleDraftFor(typed, fromComposer = typed.isNotEmpty())
            })
            SheetAction(stringResource(Res.string.composer3_watch_new), Lucide.Binoculars, {
                chat.toolsOpen = false
                chat.watch = Composer3WatchDraft(typed)
            })
        }
    }
}

@Composable
private fun modeLabel(mode: Composer3Mode): String = stringResource(
    when (mode) {
        Composer3Mode.Agent -> Res.string.composer3_mode_agent
        Composer3Mode.Plan -> Res.string.composer3_mode_plan
        Composer3Mode.Ask -> Res.string.composer3_mode_ask
    },
)

/** The card's fields for [text]: its schedule read from it when it says when, else left for the user to write. */
internal fun scheduleDraftFor(text: String, fromComposer: Boolean, reminder: Boolean = false): Composer3ScheduleDraft {
    val clock = composer3Clock()
    val intent = Composer3SchedulePhrases.parse(text, clock)
    if (intent != null) {
        return Composer3ScheduleDraft(intent.prompt, intent.whenAt.gatewaySchedule(clock.offsetMinutes), intent.name, intent.whenAt, fromComposer)
    }
    if (reminder) {
        // A reminder about a message: tomorrow at 9 to start with.
        val at = dev.hermeskotlin.core.composer3.Composer3When.Once(clock.epochDay + 1, 9, 0)
        val task = text.trim().take(300)
        val intentLike = dev.hermeskotlin.core.composer3.Composer3ScheduleIntent(at, task, reminder = true)
        return Composer3ScheduleDraft(intentLike.prompt, at.gatewaySchedule(clock.offsetMinutes), intentLike.name, at, fromComposer)
    }
    return Composer3ScheduleDraft(prompt = text, schedule = "", name = text.lineSequence().firstOrNull().orEmpty().take(60), fromComposer = fromComposer)
}

internal fun newPromptId(): String = "p" + Random.nextLong().toULong().toString(36)

/** The saved prompt being edited, if any, in one place (a chat's sheets, or Settings). */
class Composer3PromptEdit {
    var editing by mutableStateOf<Composer3SavedPrompt?>(null)
}

// --- Saved prompts ---

@Composable
private fun PromptsSheet(chat: Composer3Chat) {
    val prompts = LocalAppSettings.current.composer3.savedPrompts
    val search = remember { TextFieldState() }
    var reordering by remember { mutableStateOf(false) }
    val query = search.text.toString()
    val shown = remember(prompts, query) { prompts.matching(query) }
    BottomSheet(visible = chat.promptsOpen, onDismiss = { chat.promptsOpen = false; reordering = false }) {
        SheetHeader(stringResource(Res.string.composer3_prompts_title), stringResource(Res.string.composer3_prompts_subtitle))
        if (prompts.size > 5) {
            TextField(search, Modifier.fillMaxWidth().padding(horizontal = 18.dp), placeholder = stringResource(Res.string.composer3_search), leadingIcon = Lucide.Search, clearable = true)
        }
        Column(Modifier.fillMaxWidth().heightIn(max = 380.dp).verticalScroll(rememberScrollState())) {
            if (shown.isEmpty()) {
                Text(
                    stringResource(Res.string.composer3_prompts_none),
                    style = Theme[typography][bodySmall], color = Theme[colors][textTertiary],
                    modifier = Modifier.padding(horizontal = 18.dp, vertical = 12.dp),
                )
            }
            shown.forEach { prompt ->
                PromptRow(
                    prompt,
                    reordering = reordering,
                    canSend = chat.connected,
                    onUse = {
                        chat.promptsOpen = false
                        chat.usePrompt(prompt)
                    },
                    onSend = {
                        chat.promptsOpen = false
                        chat.usePrompt(prompt.copy(sendNow = true))
                    },
                    onEdit = { chat.promptEdit.editing = prompt },
                    onMove = { by -> chat.update { it.withPromptMoved(prompt.id, by) } },
                )
            }
        }
        SheetAction(stringResource(Res.string.composer3_prompt_new), Lucide.Plus, { chat.promptEdit.editing = Composer3SavedPrompt(newPromptId(), "", "") })
        if (prompts.size > 1 && query.isBlank()) {
            SheetAction(stringResource(if (reordering) Res.string.composer3_prompts_reorder_done else Res.string.composer3_prompts_reorder), Lucide.ChevronDown, { reordering = !reordering })
        }
        SheetAction(stringResource(Res.string.composer3_prompts_restore), Lucide.RotateCcw, { chat.update { it.withBuiltInsRestored() } })
    }
    PromptEditor(chat.promptEdit, prompts, chat::update)
}

@Composable
private fun PromptRow(
    prompt: Composer3SavedPrompt,
    reordering: Boolean,
    canSend: Boolean,
    onUse: () -> Unit,
    onSend: () -> Unit,
    onEdit: () -> Unit,
    onMove: (Int) -> Unit,
    editable: Boolean = false,
) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = 52.dp).clickable(enabled = !reordering || editable, onClick = onUse).padding(start = 18.dp, end = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f).padding(vertical = 6.dp)) {
            Text(prompt.label.ifBlank { prompt.text.take(40) }, style = Theme[typography][body].copy(fontWeight = FontWeight.Medium), color = Theme[colors][text], maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(prompt.text.replace('\n', ' '), style = Theme[typography][caption], color = Theme[colors][textTertiary], maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (prompt.trigger.isNotBlank()) {
                Text(stringResource(Res.string.composer3_prompt_trigger_shown, prompt.trigger), style = Theme[typography][caption], color = Theme[colors][accent], maxLines = 1)
            }
        }
        if (editable) IconButton(Lucide.Pencil, contentDescription = stringResource(Res.string.composer3_prompt_edit, prompt.label), onClick = onEdit, iconSize = 16.dp)
        if (reordering) {
            IconButton(Lucide.ChevronUp, contentDescription = stringResource(Res.string.composer3_move_up), onClick = { onMove(-1) }, iconSize = 16.dp)
            IconButton(Lucide.ChevronDown, contentDescription = stringResource(Res.string.composer3_move_down), onClick = { onMove(1) }, iconSize = 16.dp)
        } else {
            if (canSend) IconButton(Lucide.Send, contentDescription = stringResource(Res.string.composer3_prompt_send, prompt.label), onClick = onSend, iconSize = 16.dp)
            IconButton(Lucide.Pencil, contentDescription = stringResource(Res.string.composer3_prompt_edit, prompt.label), onClick = onEdit, iconSize = 16.dp)
        }
    }
}

@Composable
internal fun PromptEditor(
    edit: Composer3PromptEdit,
    prompts: List<Composer3SavedPrompt>,
    update: ((dev.hermeskotlin.core.composer3.Composer3Settings) -> dev.hermeskotlin.core.composer3.Composer3Settings) -> Unit,
) {
    val editing = edit.editing
    val existing = editing != null && prompts.any { it.id == editing.id }
    val labelField = remember(editing?.id) { TextFieldState(editing?.label.orEmpty()) }
    val textField = remember(editing?.id) { TextFieldState(editing?.text.orEmpty()) }
    val triggerField = remember(editing?.id) { TextFieldState(editing?.trigger.orEmpty()) }
    var sendNow by remember(editing?.id) { mutableStateOf(editing?.sendNow == true) }
    var pinned by remember(editing?.id) { mutableStateOf(editing?.pinned == true) }
    Dialog(
        visible = editing != null,
        onDismissRequest = { edit.editing = null },
        title = stringResource(if (existing) Res.string.composer3_prompt_edit_title else Res.string.composer3_prompt_new),
        actions = {
            if (existing) {
                Button(stringResource(Res.string.composer3_delete), onClick = {
                    editing?.let { e -> update { it.withoutPrompt(e.id) } }
                    edit.editing = null
                }, variant = ButtonVariant.Ghost, size = ButtonSize.Small)
            }
            Button(stringResource(Res.string.composer3_cancel), onClick = { edit.editing = null }, variant = ButtonVariant.Ghost, size = ButtonSize.Small)
            Button(stringResource(Res.string.composer3_save), onClick = {
                val e = editing ?: return@Button
                val body = textField.text.toString()
                if (body.isBlank()) return@Button
                update {
                    it.withPrompt(
                        e.copy(
                            label = labelField.text.toString().ifBlank { body.trim().lineSequence().first().take(40) },
                            text = body,
                            trigger = triggerField.text.toString(),
                            sendNow = sendNow,
                            pinned = pinned,
                        ),
                    )
                }
                edit.editing = null
            }, size = ButtonSize.Small, enabled = textField.text.isNotBlank())
        },
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            TextField(labelField, Modifier.fillMaxWidth(), label = stringResource(Res.string.composer3_prompt_label))
            TextField(textField, Modifier.fillMaxWidth(), label = stringResource(Res.string.composer3_prompt_text), singleLine = false, maxLines = 8)
            TextField(
                triggerField, Modifier.fillMaxWidth(),
                label = stringResource(Res.string.composer3_prompt_trigger),
                supportingText = stringResource(Res.string.composer3_prompt_trigger_detail),
            )
            ToggleRow(stringResource(Res.string.composer3_prompt_send_now), sendNow) { sendNow = it }
            ToggleRow(stringResource(Res.string.composer3_prompt_pinned), pinned) { pinned = it }
        }
    }
}

@Composable
internal fun ToggleRow(title: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = 44.dp).clickable { onChange(!checked) }
            .semantics(mergeDescendants = true) { role = Role.Switch; selected = checked },
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(title, style = Theme[typography][bodySmall], color = Theme[colors][text], modifier = Modifier.weight(1f))
        Switch(checked)
    }
}

// --- Schedule this: the card that makes a cron job, only on the user's Schedule. ---

@Composable
private fun ScheduleSheet(chat: Composer3Chat) {
    val draft = chat.schedule
    val promptField = remember(draft?.prompt, draft?.name) { TextFieldState(draft?.prompt.orEmpty()) }
    val scheduleField = remember(draft?.prompt, draft?.name) { TextFieldState(draft?.schedule.orEmpty()) }
    var editingWhen by remember(draft?.prompt, draft?.name) { mutableStateOf(draft?.words == null) }
    val made = stringResource(Res.string.composer3_schedule_made, draft?.name.orEmpty())
    val failed = stringResource(Res.string.composer3_schedule_failed)
    BottomSheet(visible = draft != null, onDismiss = { chat.schedule = null }) {
        if (draft != null) {
        SheetHeader(stringResource(Res.string.composer3_schedule_title), stringResource(Res.string.composer3_schedule_cost))
        Column(Modifier.padding(horizontal = 18.dp).padding(bottom = 12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            val words = draft.words
            if (words != null && !editingWhen) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(stringResource(Res.string.composer3_schedule_when), style = Theme[typography][label], color = Theme[colors][textSecondary])
                        Text(composer3WhenWords(words), style = Theme[typography][body].copy(fontWeight = FontWeight.Medium), color = Theme[colors][text])
                    }
                    Button(stringResource(Res.string.composer3_change), onClick = { editingWhen = true }, variant = ButtonVariant.Ghost, size = ButtonSize.Small)
                }
            } else {
                TextField(
                    scheduleField, Modifier.fillMaxWidth(),
                    label = stringResource(Res.string.composer3_schedule_when),
                    placeholder = stringResource(Res.string.composer3_schedule_when_hint),
                    supportingText = stringResource(Res.string.composer3_schedule_when_detail),
                )
            }
            TextField(promptField, Modifier.fillMaxWidth(), label = stringResource(Res.string.composer3_schedule_what), singleLine = false, maxLines = 6)
            draft.error?.let { Text(it, style = Theme[typography][bodySmall], color = Theme[colors][danger]) }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(
                    stringResource(Res.string.composer3_schedule_confirm),
                    onClick = {
                        val jobs = chat.jobs ?: return@Button
                        val schedule = scheduleField.text.toString().trim()
                        val prompt = promptField.text.toString().trim()
                        if (schedule.isEmpty() || prompt.isEmpty()) return@Button
                        chat.schedule = draft.copy(busy = true, error = null)
                        chat.launch {
                            when (val r = jobs.create(chat.gateway, draft.name.ifBlank { prompt.take(60) }, prompt, schedule, chat.profile)) {
                                is ApiResult.Success -> {
                                    if (draft.fromComposer) chat.actions.composer.clearText()
                                    chat.schedule = null
                                    chat.say(made)
                                }
                                is ApiResult.Failed -> chat.schedule = draft.copy(busy = false, error = r.message.ifBlank { failed })
                                else -> chat.schedule = draft.copy(busy = false, error = failed)
                            }
                        }
                    },
                    size = ButtonSize.Small,
                    loading = draft.busy,
                    enabled = !draft.busy && chat.connected && promptField.text.isNotBlank() && scheduleField.text.isNotBlank(),
                    leadingIcon = Lucide.CalendarPlus,
                )
                if (draft.fromComposer) {
                    Button(stringResource(Res.string.composer3_schedule_just_send), onClick = {
                        chat.schedule = null
                        chat.dismissedSuggestion = chat.actions.composer.text.toString()
                        chat.actions.send()
                    }, variant = ButtonVariant.Outline, size = ButtonSize.Small, enabled = chat.connected && !draft.busy)
                }
            }
        }
        }
    }
}

// --- Watch: a cron job named "Watch: …" that reports one value each run. ---

private val WATCH_EVERY = listOf("every 1h", "every 6h", "0 9 * * *")

@Composable
private fun WatchSheet(chat: Composer3Chat) {
    val draft = chat.watch
    val whatField = remember(draft?.what) { TextFieldState(draft?.what.orEmpty()) }
    var every by remember(draft?.what) { mutableStateOf(draft?.schedule ?: WATCH_EVERY.first()) }
    val everyLabels = mapOf(
        WATCH_EVERY[0] to stringResource(Res.string.composer3_when_every_hour),
        WATCH_EVERY[1] to stringResource(Res.string.composer3_when_every_hours, 6),
        WATCH_EVERY[2] to stringResource(Res.string.composer3_when_daily, "09:00"),
    )
    val made = stringResource(Res.string.composer3_watch_made)
    val failed = stringResource(Res.string.composer3_schedule_failed)
    BottomSheet(visible = draft != null, onDismiss = { chat.watch = null }) {
        if (draft != null) {
        SheetHeader(stringResource(Res.string.composer3_watch_title), stringResource(Res.string.composer3_watch_cost))
        Column(Modifier.padding(horizontal = 18.dp).padding(bottom = 12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            TextField(whatField, Modifier.fillMaxWidth(), label = stringResource(Res.string.composer3_watch_what), placeholder = stringResource(Res.string.composer3_watch_what_hint), singleLine = false, maxLines = 4)
            Text(stringResource(Res.string.composer3_watch_how_often), style = Theme[typography][label], color = Theme[colors][textSecondary])
            SegmentedControl(WATCH_EVERY, every, onSelect = { every = it }, optionLabel = { everyLabels.getValue(it) })
            draft.error?.let { Text(it, style = Theme[typography][bodySmall], color = Theme[colors][danger]) }
            Button(
                stringResource(Res.string.composer3_watch_confirm),
                onClick = {
                    val jobs = chat.jobs ?: return@Button
                    val what = whatField.text.toString().trim()
                    if (what.isEmpty()) return@Button
                    chat.watch = draft.copy(busy = true, error = null)
                    chat.launch {
                        when (val r = jobs.watch(chat.gateway, what, every, chat.profile)) {
                            is ApiResult.Success -> {
                                chat.watch = null
                                chat.say(made)
                            }
                            is ApiResult.Failed -> chat.watch = draft.copy(busy = false, error = r.message.ifBlank { failed })
                            else -> chat.watch = draft.copy(busy = false, error = failed)
                        }
                    }
                },
                size = ButtonSize.Small,
                loading = draft.busy,
                enabled = !draft.busy && chat.connected && whatField.text.isNotBlank(),
                leadingIcon = Lucide.Binoculars,
            )
        }
        }
    }
}

// --- Outline: prompts and the headings inside replies. ---

@Composable
private fun OutlineSheet(chat: Composer3Chat) {
    val search = remember { TextFieldState() }
    val entries = remember(chat.messages) { composer3Outline(chat.messages) }
    val query = search.text.toString()
    val shown = remember(entries, query) { entries.filtered(query) }
    BottomSheet(visible = chat.outlineOpen, onDismiss = { chat.outlineOpen = false }) {
        SheetHeader(stringResource(Res.string.composer3_outline_title), stringResource(Res.string.composer3_outline_subtitle))
        TextField(search, Modifier.fillMaxWidth().padding(horizontal = 18.dp), placeholder = stringResource(Res.string.composer3_outline_filter), leadingIcon = Lucide.Search, clearable = true)
        Column(Modifier.fillMaxWidth().heightIn(max = 420.dp).verticalScroll(rememberScrollState()).padding(vertical = 6.dp)) {
            if (shown.isEmpty()) {
                Text(stringResource(Res.string.composer3_outline_none), style = Theme[typography][bodySmall], color = Theme[colors][textTertiary], modifier = Modifier.padding(18.dp))
            }
            shown.forEach { entry ->
                val prompt = entry.level == 0
                Row(
                    Modifier.fillMaxWidth().heightIn(min = 40.dp)
                        .clickable {
                            chat.outlineOpen = false
                            chat.jumpTo(entry.index, entry.messageKey, entry.fraction)
                        }
                        .padding(start = 18.dp + (if (prompt) 0 else (entry.level - 1).coerceAtMost(3) * 12 + 22).dp, end = 18.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    if (prompt) UnstyledIcon(Lucide.MessageSquare, contentDescription = null, tint = Theme[colors][textTertiary], modifier = Modifier.size(14.dp))
                    Text(
                        entry.title,
                        style = if (prompt) Theme[typography][bodySmall] else Theme[typography][body].copy(fontWeight = if (entry.level <= 2) FontWeight.SemiBold else FontWeight.Normal),
                        color = Theme[colors][if (prompt) textSecondary else text],
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}

// --- Chat display: this chat's own display settings. ---

private enum class Tri { Default, On, Off }

@Composable
private fun DisplaySheet(chat: Composer3Chat) {
    val settings = LocalAppSettings.current
    val display = settings.composer3.displayFor(chat.key)
    val labels = mapOf(
        Tri.Default to stringResource(Res.string.composer3_display_default),
        Tri.On to stringResource(Res.string.composer3_display_on),
        Tri.Off to stringResource(Res.string.composer3_display_off),
    )
    BottomSheet(visible = chat.displayOpen, onDismiss = { chat.displayOpen = false }) {
        SheetHeader(stringResource(Res.string.composer3_display_title), stringResource(Res.string.composer3_display_subtitle))
        Column(Modifier.heightIn(max = 460.dp).verticalScroll(rememberScrollState()).padding(horizontal = 18.dp).padding(bottom = 12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            DisplayRow(stringResource(Res.string.composer3_display_tools), display.showToolActivity, settings.showToolActivity, labels) { chat.setDisplay(display.copy(showToolActivity = it)) }
            DisplayRow(stringResource(Res.string.composer3_display_thinking), display.showReasoning, settings.showReasoning, labels) { chat.setDisplay(display.copy(showReasoning = it)) }
            DisplayRow(stringResource(Res.string.composer3_display_usage), display.showUsage, settings.showUsage, labels) { chat.setDisplay(display.copy(showUsage = it)) }
            DisplayRow(stringResource(Res.string.composer3_display_times), display.showTimestamps, settings.showTimestamps, labels) { chat.setDisplay(display.copy(showTimestamps = it)) }
            DisplayRow(stringResource(Res.string.composer3_display_links), display.showLinkPreviews, settings.showLinkPreviews, labels) { chat.setDisplay(display.copy(showLinkPreviews = it)) }
            DisplayRow(stringResource(Res.string.composer3_display_wrap), display.wrapCode, settings.wrapCode, labels) { chat.setDisplay(display.copy(wrapCode = it)) }
            // This chat's text size, and its one-tap reset (composer4/Composer4TextSize.kt).
            dev.hermeskotlin.ui.composer4.Composer4TextSizeRow(display.textScale) { chat.setDisplay(display.copy(textScale = it)) }
            Button(
                stringResource(Res.string.composer3_display_reset),
                onClick = { chat.setDisplay(Composer3ChatDisplay()) },
                variant = ButtonVariant.Outline, size = ButtonSize.Small, enabled = !display.isEmpty,
            )
        }
    }
}

@Composable
private fun DisplayRow(title: String, value: Boolean?, global: Boolean, labels: Map<Tri, String>, onChange: (Boolean?) -> Unit) {
    val now = when (value) {
        null -> Tri.Default
        true -> Tri.On
        false -> Tri.Off
    }
    val defaultWord = labels.getValue(if (global) Tri.On else Tri.Off)
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(title, style = Theme[typography][bodySmall].copy(fontWeight = FontWeight.Medium), color = Theme[colors][text])
        SegmentedControl(
            Tri.entries, now,
            onSelect = { onChange(if (it == Tri.Default) null else it == Tri.On) },
            optionLabel = { if (it == Tri.Default) "${labels.getValue(it)} ($defaultWord)" else labels.getValue(it) },
        )
    }
}

// --- Reactions with any emoji. ---

@Composable
private fun EmojiSheet(chat: Composer3Chat) {
    val key = chat.reactingTo
    val search = remember { TextFieldState() }
    var group by remember { mutableStateOf<Composer3EmojiGroup?>(null) }
    val query = search.text.toString()
    val current = (chat.messages.firstOrNull { it.key == key } as? ChatMessage.Assistant)?.userReaction
    val shown = remember(query, group) {
        val found = composer3EmojiSearch(query)
        if (query.isBlank() && group != null) found.filter { it.group == group } else found
    }
    val groupNames = Composer3EmojiGroup.entries.associateWith { emojiGroupName(it) }
    BottomSheet(visible = key != null, onDismiss = { chat.reactingTo = null }) {
        SheetHeader(stringResource(Res.string.composer3_react_title), stringResource(Res.string.composer3_react_subtitle))
        TextField(search, Modifier.fillMaxWidth().padding(horizontal = 18.dp), placeholder = stringResource(Res.string.composer3_react_search), leadingIcon = Lucide.Search, clearable = true)
        if (query.isBlank()) {
            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 14.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Chip(stringResource(Res.string.composer3_react_all), selected = group == null, onClick = { group = null })
                Composer3EmojiGroup.entries.forEach { g -> Chip(groupNames.getValue(g), selected = group == g, onClick = { group = g }) }
            }
        }
        LazyVerticalGrid(
            GridCells.Adaptive(48.dp),
            Modifier.fillMaxWidth().heightIn(max = 340.dp).padding(horizontal = 12.dp, vertical = 8.dp),
        ) {
            items(shown, key = { it.emoji + it.group }) { e ->
                val on = e.emoji == current
                Box(
                    Modifier.size(48.dp)
                        .background(if (on) Theme[colors][accentSoft] else androidx.compose.ui.graphics.Color.Transparent, RoundedCornerShape(10.dp))
                        .clickable {
                            val reply = key ?: return@clickable
                            chat.reactingTo = null
                            chat.actions.reactWithEmoji(reply, e.emoji)
                        }
                        .semantics {
                            role = Role.Button
                            contentDescription = e.words.substringBefore(' ').ifEmpty { e.emoji }
                            selected = on
                        },
                    contentAlignment = Alignment.Center,
                ) {
                    Text(e.emoji, style = Theme[typography][body].copy(fontSize = 24.sp))
                }
            }
        }
        if (shown.isEmpty()) {
            Text(stringResource(Res.string.composer3_react_none), style = Theme[typography][bodySmall], color = Theme[colors][textTertiary], modifier = Modifier.padding(18.dp))
        }
    }
}

@Composable
private fun emojiGroupName(group: Composer3EmojiGroup): String = stringResource(
    when (group) {
        Composer3EmojiGroup.Smileys -> Res.string.composer3_emoji_smileys
        Composer3EmojiGroup.People -> Res.string.composer3_emoji_people
        Composer3EmojiGroup.Nature -> Res.string.composer3_emoji_nature
        Composer3EmojiGroup.Food -> Res.string.composer3_emoji_food
        Composer3EmojiGroup.Activities -> Res.string.composer3_emoji_activities
        Composer3EmojiGroup.Travel -> Res.string.composer3_emoji_travel
        Composer3EmojiGroup.Objects -> Res.string.composer3_emoji_objects
        Composer3EmojiGroup.Symbols -> Res.string.composer3_emoji_symbols
    },
)

// --- Forward: pick a chat or bot, see what goes where, then it lands as a draft there. ---

/** Where a forward goes: a stored chat, a bot's chat, or a new chat. */
private sealed interface ForwardTarget {
    val name: String

    data class Chat(val summary: SessionSummary, override val name: String) : ForwardTarget
    data class Bot(val bot: String, override val name: String) : ForwardTarget
    data class New(override val name: String) : ForwardTarget
}

@Composable
private fun ForwardSheet(chat: Composer3Chat) {
    val message = chat.forwarding
    val search = remember(message?.key) { TextFieldState() }
    var picked by remember(message?.key) { mutableStateOf<ForwardTarget?>(null) }
    var chats by remember(message?.key) { mutableStateOf<List<SessionSummary>?>(null) }
    val query = search.text.toString().trim()
    val api = chat.sessionsApi
    LaunchedEffect(message?.key, api) {
        if (message == null || api == null) return@LaunchedEffect
        snapshotFlow { search.text.toString().trim() }.collect { q ->
            if (q.isNotEmpty()) delay(300)
            val result = if (q.isEmpty()) {
                (api.list(chat.gateway, limit = 40, profile = chat.profile) as? ApiResult.Success)?.value?.sessions
            } else {
                (api.search(chat.gateway, q, 30, chat.profile) as? ApiResult.Success)?.value
            }
            chats = result.orEmpty().filter { it.id != chat.sessionId && !it.archived }
        }
    }
    val faces = LocalBotFaces.current
    val bots = remember(faces, query, chat.botName) {
        faces.bots.filter { it.name != chat.botName && (query.isEmpty() || it.label.contains(query, ignoreCase = true) || it.name.contains(query, ignoreCase = true)) }
    }
    val title = chat.title?.takeIf { it.isNotBlank() } ?: stringResource(Res.string.composer3_forward_this_chat)
    val header = stringResource(if (message is ChatMessage.User) Res.string.composer3_forward_header_prompt else Res.string.composer3_forward_header_reply, title)
    val forwarded = message?.let { composer3ForwardText(header, forwardBody(it)) }.orEmpty()
    val newChat = stringResource(Res.string.composer3_forward_new_chat)
    BottomSheet(visible = message != null, onDismiss = { chat.forwarding = null }, onEscape = { if (picked != null) picked = null else chat.forwarding = null }) {
        val target = picked
        if (target == null) {
            SheetHeader(stringResource(Res.string.composer3_forward_title), stringResource(Res.string.composer3_forward_subtitle))
            TextField(search, Modifier.fillMaxWidth().padding(horizontal = 18.dp), placeholder = stringResource(Res.string.composer3_forward_search), leadingIcon = Lucide.Search, clearable = true)
            Column(Modifier.fillMaxWidth().heightIn(max = 400.dp).verticalScroll(rememberScrollState()).padding(vertical = 4.dp)) {
                if (chat.sessionId != null && query.isEmpty()) SheetAction(newChat, Lucide.MessageSquarePlus, { picked = ForwardTarget.New(newChat) })
                bots.forEach { bot -> SheetAction(stringResource(Res.string.composer3_forward_bot, bot.label), Lucide.Bot, { picked = ForwardTarget.Bot(bot.name, bot.label) }, maxLines = 1) }
                val list = chats
                if (list == null) {
                    Text(stringResource(Res.string.composer3_loading), style = Theme[typography][bodySmall], color = Theme[colors][textTertiary], modifier = Modifier.padding(18.dp))
                } else {
                    list.forEach { s -> SheetAction(s.displayTitle, Lucide.MessageSquare, { picked = ForwardTarget.Chat(s, s.displayTitle) }, maxLines = 1) }
                    if (list.isEmpty() && bots.isEmpty()) Text(stringResource(Res.string.composer3_forward_none), style = Theme[typography][bodySmall], color = Theme[colors][textTertiary], modifier = Modifier.padding(18.dp))
                }
            }
        } else {
            SheetHeader(stringResource(Res.string.composer3_forward_to, target.name), stringResource(Res.string.composer3_forward_review))
            Column(Modifier.padding(horizontal = 18.dp).padding(bottom = 12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                val shape = RoundedCornerShape(10.dp)
                Text(
                    forwarded.trimEnd(),
                    style = Theme[typography][bodySmall], color = Theme[colors][textSecondary], maxLines = 10, overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.fillMaxWidth().background(Theme[colors][surface2], shape).border(1.dp, Theme[colors][stroke], shape).padding(10.dp),
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(stringResource(Res.string.composer3_back), onClick = { picked = null }, variant = ButtonVariant.Ghost, size = ButtonSize.Small)
                    Button(stringResource(Res.string.composer3_forward_confirm), onClick = {
                        chat.forwarding = null
                        when (target) {
                            is ForwardTarget.Chat -> chat.forwardToChat(target.summary.id, target.summary.displayTitle, forwarded)
                            is ForwardTarget.Bot -> chat.forwardToBot(target.bot, forwarded)
                            is ForwardTarget.New -> chat.forwardToNewChat(forwarded)
                        }
                    }, size = ButtonSize.Small)
                }
            }
        }
    }
}

/** What a forward quotes: a prompt's or a reply's text. */
internal fun forwardBody(message: ChatMessage): String = when (message) {
    is ChatMessage.User -> message.text
    is ChatMessage.Assistant -> message.text
    else -> ""
}

/** Whether the chat menu offers the outline. */
fun Composer3Chat.offersOutline(): Boolean = composer3HasOutline(messages)

/**
 * Settings › Saved prompts: the list to add to, edit, reorder and delete, and the ready-made ones to bring back. The
 * prompts stay on this device (and in its settings backup).
 */
@Composable
fun Composer3PromptsManager(
    visible: Boolean,
    prompts: List<Composer3SavedPrompt>,
    update: ((dev.hermeskotlin.core.composer3.Composer3Settings) -> dev.hermeskotlin.core.composer3.Composer3Settings) -> Unit,
    onDismiss: () -> Unit,
) {
    val edit = remember { Composer3PromptEdit() }
    BottomSheet(visible = visible, onDismiss = onDismiss) {
        SheetHeader(stringResource(Res.string.composer3_prompts_title), stringResource(Res.string.composer3_prompts_manage_subtitle))
        Column(Modifier.fillMaxWidth().heightIn(max = 420.dp).verticalScroll(rememberScrollState())) {
            prompts.forEach { prompt ->
                PromptRow(
                    prompt, reordering = true, canSend = false,
                    onUse = { edit.editing = prompt }, onSend = {}, onEdit = { edit.editing = prompt },
                    onMove = { by -> update { it.withPromptMoved(prompt.id, by) } },
                    editable = true,
                )
            }
        }
        SheetAction(stringResource(Res.string.composer3_prompt_new), Lucide.Plus, { edit.editing = Composer3SavedPrompt(newPromptId(), "", "") })
        SheetAction(stringResource(Res.string.composer3_prompts_restore), Lucide.RotateCcw, { update { it.withBuiltInsRestored() } })
    }
    PromptEditor(edit, prompts, update)
}

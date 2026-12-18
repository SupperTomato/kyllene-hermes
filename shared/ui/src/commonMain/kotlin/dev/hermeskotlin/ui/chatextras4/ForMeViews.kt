package dev.hermeskotlin.ui.chatextras4

import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.clearText
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.composables.icons.lucide.Bot
import com.composables.icons.lucide.Check
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.Trash2
import com.composeunstyled.Text
import com.composeunstyled.UnstyledIcon
import com.composeunstyled.theme.Theme
import dev.hermeskotlin.core.chatextras4.ForMeTask
import dev.hermeskotlin.core.chatextras4.ForMeTasks
import dev.hermeskotlin.core.chatextras4.forMeCandidates
import dev.hermeskotlin.designsystem.accent
import dev.hermeskotlin.designsystem.accentSoft
import dev.hermeskotlin.designsystem.bodySmall
import dev.hermeskotlin.designsystem.body
import dev.hermeskotlin.designsystem.caption
import dev.hermeskotlin.designsystem.colors
import dev.hermeskotlin.designsystem.components.*
import dev.hermeskotlin.designsystem.onAccent
import dev.hermeskotlin.designsystem.strokeStrong
import dev.hermeskotlin.designsystem.textSecondary
import dev.hermeskotlin.designsystem.textTertiary
import dev.hermeskotlin.designsystem.typography
import dev.hermeskotlin.ui.resources.*
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.stringResource

/** The main text colour, named so a `text` parameter can't shadow the token. */
private val ink get() = dev.hermeskotlin.designsystem.text

/** A round checkbox, filled in the accent once ticked. */
@Composable
internal fun ForMeCheck(done: Boolean, label: String, onToggle: () -> Unit) {
    Box(
        Modifier.size(44.dp).semantics { contentDescription = label }.clickable(role = Role.Checkbox, onClick = onToggle),
        contentAlignment = Alignment.Center,
    ) {
        Box(
            Modifier.size(22.dp)
                .then(if (done) Modifier.background(Theme[colors][accent], CircleShape) else Modifier.border(1.5.dp, Theme[colors][strokeStrong], CircleShape)),
            contentAlignment = Alignment.Center,
        ) {
            if (done) UnstyledIcon(Lucide.Check, contentDescription = null, tint = Theme[colors][onAccent], modifier = Modifier.size(14.dp))
        }
    }
}

/** One task: its round checkbox, its line (struck through once done), a mark when the agent filed it, and Remove. */
@Composable
internal fun ForMeTaskRow(task: ForMeTask, onToggle: () -> Unit, onRemove: (() -> Unit)?, chatTitle: String? = null, onOpenChat: (() -> Unit)? = null) {
    val tick = stringResource(if (task.open) Res.string.cx4_forme_tick else Res.string.cx4_forme_untick, task.text)
    Row(Modifier.fillMaxWidth().heightIn(min = 44.dp), verticalAlignment = Alignment.CenterVertically) {
        ForMeCheck(!task.open, tick, onToggle)
        Column(
            Modifier.weight(1f).padding(vertical = 6.dp).then(if (onOpenChat != null) Modifier.clickable(onClick = onOpenChat) else Modifier),
        ) {
            Text(
                task.text,
                style = Theme[typography][body].copy(textDecoration = if (task.open) null else TextDecoration.LineThrough),
                color = if (task.open) Theme[colors][ink] else Theme[colors][textTertiary],
                maxLines = 3,
                overflow = TextOverflow.Ellipsis,
            )
            if (chatTitle != null) Text(chatTitle, style = Theme[typography][caption], color = Theme[colors][textTertiary], maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        if (task.by == ForMeTask.BY_AGENT) {
            UnstyledIcon(Lucide.Bot, contentDescription = stringResource(Res.string.cx4_forme_by_agent), tint = Theme[colors][textTertiary], modifier = Modifier.padding(horizontal = 4.dp).size(14.dp))
        }
        if (onRemove != null) IconButton(Lucide.Trash2, contentDescription = stringResource(Res.string.cx4_forme_remove), onClick = onRemove)
    }
}

/** A chat's For me list: what's open, an Add field, and what's done (with Clear done). */
@Composable
internal fun ForMeSheet(visible: Boolean, store: ForMeTasks?, chatKey: String?, onDismiss: () -> Unit) {
    BottomSheet(visible = visible && store != null && chatKey != null, onDismiss = onDismiss) {
        if (store == null || chatKey == null) return@BottomSheet
        val scope = rememberCoroutineScope()
        LaunchedEffect(store) { store.load() }
        val all by store.tasks.collectAsStateWithLifecycle()
        ForMeListView(
            tasks = all[chatKey].orEmpty(),
            onAdd = { line -> scope.launch { store.add(chatKey, line) } },
            onToggle = { id -> scope.launch { store.toggle(chatKey, id) } },
            onRemove = { id -> scope.launch { store.remove(chatKey, id) } },
            onClearDone = { scope.launch { store.clearDone(chatKey) } },
        )
    }
}

/** The list itself, pure, for the sheet and for snapshots. */
@Composable
internal fun ForMeListView(
    tasks: List<ForMeTask>,
    onAdd: (String) -> Unit,
    onToggle: (String) -> Unit,
    onRemove: (String) -> Unit,
    onClearDone: () -> Unit,
    field: TextFieldState = remember { TextFieldState() },
) {
    val open = tasks.filter { it.open }
    val done = tasks.filterNot { it.open }
    SheetHeader(stringResource(Res.string.cx4_forme_title), stringResource(Res.string.cx4_forme_subtitle))
    Column(Modifier.padding(horizontal = 14.dp).padding(bottom = 12.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(2.dp)) {
        if (open.isEmpty()) {
            Text(stringResource(Res.string.cx4_forme_empty), style = Theme[typography][bodySmall], color = Theme[colors][textSecondary], modifier = Modifier.padding(6.dp))
        }
        open.forEach { task -> ForMeTaskRow(task, { onToggle(task.id) }, { onRemove(task.id) }) }
        Row(Modifier.fillMaxWidth().padding(top = 6.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            val add = {
                val line = field.text.toString()
                if (line.isNotBlank()) {
                    onAdd(line)
                    field.clearText()
                }
            }
            TextField(field, Modifier.weight(1f), placeholder = stringResource(Res.string.cx4_forme_add_hint), onKeyboardAction = { add() })
            Button(stringResource(Res.string.cx4_forme_add), onClick = add, size = ButtonSize.Small)
        }
        if (done.isNotEmpty()) {
            Row(Modifier.fillMaxWidth().padding(top = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(stringResource(Res.string.cx4_forme_done, done.size), style = Theme[typography][caption], color = Theme[colors][textTertiary], modifier = Modifier.weight(1f).padding(start = 6.dp))
                Button(stringResource(Res.string.cx4_forme_clear_done), onClick = onClearDone, variant = ButtonVariant.Ghost, size = ButtonSize.Small)
            }
            done.forEach { task -> ForMeTaskRow(task, { onToggle(task.id) }, { onRemove(task.id) }) }
        }
    }
}

/** Add to For me from a reply: its lines that could be tasks, each with a round checkbox; Add files the ticked ones. */
@Composable
fun ChatExtras4Sheets(chat: ChatExtras4Chat) {
    // A command tapped in a reply, and /restart's reconnect (CommandViews.kt).
    ChatExtras4CommandEffects(chat)
    CommandAskDialog(chat)
    ForMeSheet(chat.forMeOpen, chat.forMe, chat.forMeKey, onDismiss = { chat.forMeOpen = false })
    val from = chat.addingFrom
    BottomSheet(visible = from != null, onDismiss = { chat.addingFrom = null }) {
        val reply = from ?: return@BottomSheet
        val candidates = remember(reply.key, reply.text) { runCatching { forMeCandidates(reply.text) }.getOrDefault(emptyList()) }
        var picked by remember(reply.key) { mutableStateOf(candidates.take(1).toSet()) }
        AddForMeView(
            candidates, picked,
            onToggle = { line -> picked = if (line in picked) picked - line else picked + line },
            onAdd = {
                val key = chat.forMeKey
                val store = chat.forMe
                val lines = candidates.filter { it in picked }
                chat.addingFrom = null
                if (key != null && store != null) chat.scope.launch { lines.forEach { store.add(key, it) } }
            },
        )
    }
}

@Composable
internal fun AddForMeView(candidates: List<String>, picked: Set<String>, onToggle: (String) -> Unit, onAdd: () -> Unit) {
    SheetHeader(stringResource(Res.string.cx4_forme_add_from_reply), stringResource(Res.string.cx4_forme_pick_lines))
    Column(Modifier.padding(horizontal = 14.dp).padding(bottom = 12.dp).verticalScroll(rememberScrollState())) {
        candidates.forEach { line ->
            val ticked = line in picked
            Row(
                Modifier.fillMaxWidth().clickable { onToggle(line) }
                    .then(if (ticked) Modifier.background(Theme[colors][accentSoft], androidx.compose.foundation.shape.RoundedCornerShape(12.dp)) else Modifier),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                ForMeCheck(ticked, line) { onToggle(line) }
                Text(line, style = Theme[typography][body], color = Theme[colors][ink], modifier = Modifier.weight(1f).padding(vertical = 8.dp, horizontal = 4.dp))
            }
        }
        Row(Modifier.fillMaxWidth().padding(top = 10.dp), horizontalArrangement = Arrangement.End) {
            Button(stringResource(Res.string.cx4_forme_add_count, picked.size), onClick = onAdd, enabled = picked.isNotEmpty())
        }
    }
}

package dev.hermeskotlin.ui.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.input.clearText
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog as WindowDialog
import com.composables.icons.lucide.ArrowLeft
import com.composables.icons.lucide.Check
import com.composables.icons.lucide.Inbox
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.Mic
import com.composables.icons.lucide.Play
import com.composables.icons.lucide.Square
import com.composables.icons.lucide.Trash2
import com.composeunstyled.Text
import com.composeunstyled.UnstyledIcon
import com.composeunstyled.theme.Theme
import dev.hermeskotlin.core.gateway.GatewayUrl
import dev.hermeskotlin.core.network.ApiResult
import dev.hermeskotlin.core.voice.AudioApi
import dev.hermeskotlin.core.voice.SpeechPlayer
import dev.hermeskotlin.core.voice.SpokenAudio
import dev.hermeskotlin.core.voice.VoiceActivity
import dev.hermeskotlin.core.voice.VoiceNote
import dev.hermeskotlin.core.voice.VoiceNotesInbox
import dev.hermeskotlin.core.voice.VoicePrompt
import dev.hermeskotlin.core.voice.VoiceRecorder
import dev.hermeskotlin.designsystem.*
import dev.hermeskotlin.designsystem.components.*
import dev.hermeskotlin.ui.chat.Dictation3Nav
import dev.hermeskotlin.ui.chat.dictation3Clock
import dev.hermeskotlin.ui.components.messageTime
import dev.hermeskotlin.ui.components.uses24HourClock
import dev.hermeskotlin.ui.fullScreenDialogProperties
import dev.hermeskotlin.ui.hasVoice
import dev.hermeskotlin.ui.resources.*
import dev.hermeskotlin.ui.voice.Listening2
import dev.hermeskotlin.ui.voice.dictation3WavMillis
import dev.hermeskotlin.ui.voice.rememberMicrophonePermission
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.pluralStringResource
import org.jetbrains.compose.resources.stringResource
import org.koin.mp.KoinPlatform
import kotlin.time.Clock

/** The app's object of type [T] from Koin; null without one (a test, a preview). */
private inline fun <reified T : Any> dictation3Koin(): T? = runCatching { KoinPlatform.getKoinOrNull()?.getOrNull<T>() }.getOrNull()

/**
 * Settings › Voice › Notes inbox: spoken and typed notes captured now, put together into one prompt later and run in a
 * new chat. Shown only where the app keeps notes (never in a test without Koin). [gatewayUrl] writes down a recorded
 * note's words when asked; nothing leaves the device otherwise.
 */
@Composable
internal fun Dictation3NotesRow(gateway: String?) {
    val inbox = remember { dictation3Koin<VoiceNotesInbox>() } ?: return
    val gatewayUrl = remember(gateway) { gateway?.let(GatewayUrl::parseOrNull) }
    LaunchedEffect(inbox) { inbox.load() }
    val notes by inbox.notes.collectAsState()
    val title = stringResource(Res.string.dict3_notes_title)
    val detail = if (notes.isEmpty()) stringResource(Res.string.dict3_notes_detail) else pluralStringResource(Res.plurals.dict3_notes_count, notes.size, notes.size)
    if (!settingShown(title, detail)) return
    var open by remember { mutableStateOf(false) }
    Divider()
    NavRow(title, detail, Lucide.Inbox, onClick = { open = true })
    if (open) Dictation3NotesPage(inbox, gatewayUrl, onDismiss = { open = false })
}

@Composable
private fun Dictation3NotesPage(inbox: VoiceNotesInbox, gatewayUrl: GatewayUrl?, onDismiss: () -> Unit) {
    val notes by inbox.notes.collectAsState()
    val prompts by inbox.prompts.collectAsState()
    val scope = rememberCoroutineScope()
    var selected by remember { mutableStateOf(emptySet<String>()) }
    var building by remember { mutableStateOf(false) }
    var editingPrompt by remember { mutableStateOf<String?>(null) }
    val prompt = rememberTextFieldState()
    val typed = rememberTextFieldState()
    val player = remember { dictation3Koin<SpeechPlayer>() }
    var playing by remember { mutableStateOf<Pair<String, Job>?>(null) }
    var writing by remember { mutableStateOf(emptySet<String>()) }
    var failed by remember { mutableStateOf(emptySet<String>()) }
    fun play(note: VoiceNote) {
        playing?.second?.cancel()
        if (playing?.first == note.id) {
            playing = null
            return
        }
        val speaker = player ?: return
        val job = scope.launch {
            try {
                val audio = inbox.audio(note.id) ?: return@launch
                speaker.play(SpokenAudio(audio, note.mimeType ?: "audio/wav"))
            } finally {
                if (playing?.first == note.id) playing = null
            }
        }
        playing = note.id to job
    }
    fun writeDown(note: VoiceNote) {
        val gateway = gatewayUrl ?: return
        val audio = dictation3Koin<AudioApi>() ?: return
        writing = writing + note.id
        failed = failed - note.id
        scope.launch {
            val bytes = inbox.audio(note.id)
            val result = bytes?.let { audio.transcribe(gateway, it, note.mimeType ?: "audio/wav", null) }
            val words = (result as? ApiResult.Success)?.value?.trim()
            if (words != null) {
                val prefs = dictation3Koin<dev.hermeskotlin.core.settings.SettingsStore>()?.settings?.value
                inbox.setText(note.id, if (prefs != null) Listening2.finish(words, prefs) else words, transcribed = true)
            } else {
                failed = failed + note.id
            }
            writing = writing - note.id
        }
    }
    WindowDialog(onDismissRequest = onDismiss, properties = fullScreenDialogProperties()) {
        Column(Modifier.fillMaxSize().background(Theme[colors][background]).windowInsetsPadding(WindowInsets.safeDrawing)) {
            Row(
                Modifier.fillMaxWidth().padding(start = 4.dp, end = 8.dp, top = 6.dp, bottom = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                IconButton(Lucide.ArrowLeft, stringResource(Res.string.common_back), { if (building) building = false else onDismiss() })
                Text(
                    stringResource(if (building) Res.string.dict3_builder_title else Res.string.dict3_notes_title),
                    Modifier.weight(1f),
                    style = Theme[typography][title],
                    color = Theme[colors][text],
                )
            }
            if (building) {
                Dictation3PromptBuilder(
                    prompt = prompt,
                    onSave = {
                        scope.launch { editingPrompt = inbox.savePrompt(prompt.text.toString(), editingPrompt)?.id }
                    },
                    onRun = {
                        val text = prompt.text.toString().trim()
                        if (text.isNotEmpty() && Dictation3Nav.runInNewChat(text)) onDismiss()
                    },
                )
                return@Column
            }
            LazyColumn(
                Modifier.weight(1f).fillMaxWidth(),
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 16.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                item {
                    Dictation3NoteCapture(
                        typed = typed,
                        onAdd = {
                            val text = typed.text.toString()
                            typed.clearText()
                            scope.launch { inbox.addText(text) }
                        },
                        onRecorded = { bytes, mime -> scope.launch { inbox.addRecording(bytes, mime, dictation3WavMillis(bytes)) } },
                    )
                }
                if (notes.isEmpty()) {
                    item {
                        Text(
                            stringResource(Res.string.dict3_notes_empty),
                            Modifier.padding(vertical = 24.dp),
                            style = Theme[typography][bodySmall],
                            color = Theme[colors][textSecondary],
                        )
                    }
                }
                items(notes, key = { it.id }) { note ->
                    Dictation3NoteCard(
                        note = note,
                        selected = note.id in selected,
                        playing = playing?.first == note.id,
                        writing = note.id in writing,
                        failed = note.id in failed,
                        canWriteDown = gatewayUrl != null,
                        onSelect = { selected = if (note.id in selected) selected - note.id else selected + note.id },
                        onPlay = { play(note) },
                        onWriteDown = { writeDown(note) },
                        onDelete = {
                            selected = selected - note.id
                            scope.launch { inbox.delete(listOf(note.id)) }
                        },
                    )
                }
                if (prompts.isNotEmpty()) {
                    item {
                        Text(
                            stringResource(Res.string.dict3_prompts_saved),
                            Modifier.padding(top = 16.dp),
                            style = Theme[typography][caption],
                            color = Theme[colors][textTertiary],
                        )
                    }
                    items(prompts, key = { "p-" + it.id }) { saved ->
                        Dictation3SavedPromptCard(
                            saved,
                            onOpen = {
                                prompt.setTextAndPlaceCursorAtEnd(saved.text)
                                editingPrompt = saved.id
                                building = true
                            },
                            onDelete = { scope.launch { inbox.deletePrompt(saved.id) } },
                        )
                    }
                }
            }
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (selected.isNotEmpty()) {
                    Button(stringResource(Res.string.dict3_notes_delete_selected), onClick = {
                        val gone = selected
                        selected = emptySet()
                        scope.launch { inbox.delete(gone) }
                    }, variant = ButtonVariant.Ghost, size = ButtonSize.Small)
                }
                Button(
                    if (selected.isEmpty()) stringResource(Res.string.dict3_builder_open)
                    else pluralStringResource(Res.plurals.dict3_notes_add_to_prompt, selected.size, selected.size),
                    onClick = {
                        val picked = notes.filter { it.id in selected }
                        val added = VoiceNotesInbox.compose(picked)
                        val before = prompt.text.toString().trimEnd()
                        if (added.isNotEmpty()) prompt.setTextAndPlaceCursorAtEnd(if (before.isEmpty()) added else "$before\n\n$added")
                        selected = emptySet()
                        building = true
                    },
                    size = ButtonSize.Small,
                )
            }
        }
    }
}

/** Typing a note, or recording one: tap the mic to start, again to stop. */
@Composable
private fun Dictation3NoteCapture(
    typed: androidx.compose.foundation.text.input.TextFieldState,
    onAdd: () -> Unit,
    onRecorded: (ByteArray, String) -> Unit,
) {
    val recorder = remember { dictation3Koin<VoiceRecorder>() }
    val microphone = rememberMicrophonePermission()
    val scope = rememberCoroutineScope()
    var recording by remember { mutableStateOf<Job?>(null) }
    var startedAt by remember { mutableLongStateOf(0L) }
    var now by remember { mutableLongStateOf(0L) }
    var failed by remember { mutableStateOf(false) }
    LaunchedEffect(recording) {
        while (recording != null) {
            now = Clock.System.now().toEpochMilliseconds()
            delay(250)
        }
    }
    Column(Modifier.fillMaxWidth().padding(top = 4.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        TextField(typed, Modifier.fillMaxWidth(), placeholder = stringResource(Res.string.dict3_notes_write), singleLine = false, maxLines = 6)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            Button(stringResource(Res.string.dict3_notes_add), onClick = onAdd, enabled = typed.text.isNotBlank(), size = ButtonSize.Small)
            if (recorder != null && hasVoice) {
                val label = if (recording != null) stringResource(Res.string.dict3_notes_stop_recording, dictation3Clock((now - startedAt).coerceAtLeast(0)))
                else stringResource(Res.string.dict3_notes_record)
                Button(label, onClick = {
                    if (recording != null) {
                        recorder.finish()
                        return@Button
                    }
                    microphone.withMicrophone(onDenied = { failed = true }) {
                        failed = false
                        startedAt = Clock.System.now().toEpochMilliseconds()
                        recording = scope.launch {
                            try {
                                val heard = recorder.record(VoiceActivity(silenceMs = NOTE_MAX_MS, idleMs = 0, maxMs = NOTE_MAX_MS))
                                if (heard.bytes.isNotEmpty()) onRecorded(heard.bytes, heard.mimeType)
                            } catch (e: kotlinx.coroutines.CancellationException) {
                                throw e
                            } catch (_: Exception) {
                                failed = true
                            } finally {
                                recording = null
                            }
                        }
                    }
                }, variant = ButtonVariant.Secondary, size = ButtonSize.Small, leadingIcon = if (recording != null) Lucide.Square else Lucide.Mic)
            }
        }
        if (failed) Text(stringResource(Res.string.dict3_memo_failed), style = Theme[typography][caption], color = Theme[colors][danger])
    }
}

@Composable
private fun Dictation3NoteCard(
    note: VoiceNote,
    selected: Boolean,
    playing: Boolean,
    writing: Boolean,
    failed: Boolean,
    canWriteDown: Boolean,
    onSelect: () -> Unit,
    onPlay: () -> Unit,
    onWriteDown: () -> Unit,
    onDelete: () -> Unit,
) {
    val shape = RoundedCornerShape(Theme[radii][radiusMedium])
    val edge = if (selected) Theme[colors][accent] else Theme[colors][stroke]
    Row(
        Modifier.fillMaxWidth().background(Theme[colors][surface], shape).border(1.dp, edge, shape).clickable(onClick = onSelect).padding(10.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.Top,
    ) {
        Box(
            Modifier.padding(top = 2.dp).size(20.dp)
                .background(if (selected) Theme[colors][accent] else Theme[colors][surface2], RoundedCornerShape(5.dp))
                .border(1.dp, edge, RoundedCornerShape(5.dp)),
            contentAlignment = Alignment.Center,
        ) {
            if (selected) UnstyledIcon(Lucide.Check, contentDescription = null, tint = Theme[colors][onAccent], modifier = Modifier.size(14.dp))
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(
                listOfNotNull(
                    messageTime(note.createdAt / 1000.0, uses24HourClock()),
                    if (note.audio) stringResource(Res.string.dict3_memo_title, dictation3Clock(note.millis)) else null,
                ).joinToString(" · "),
                style = Theme[typography][caption],
                color = Theme[colors][textTertiary],
            )
            when {
                note.text.isNotBlank() -> Text(note.text, style = Theme[typography][body], color = Theme[colors][text], maxLines = 8, overflow = TextOverflow.Ellipsis)
                writing -> Text(stringResource(Res.string.dict3_memo_words_writing), style = Theme[typography][bodySmall], color = Theme[colors][textSecondary])
                failed -> Text(stringResource(Res.string.dict3_memo_words_failed), style = Theme[typography][bodySmall], color = Theme[colors][danger])
                else -> Text(stringResource(Res.string.dict3_notes_pending), style = Theme[typography][bodySmall], color = Theme[colors][textSecondary])
            }
            if (note.pending && canWriteDown && !writing) {
                Button(stringResource(Res.string.dict3_notes_write_down), onClick = onWriteDown, variant = ButtonVariant.Secondary, size = ButtonSize.Small)
            }
        }
        if (note.audio) IconButton(if (playing) Lucide.Square else Lucide.Play, stringResource(if (playing) Res.string.dict3_memo_stop_playing else Res.string.dict3_memo_play), onPlay, iconSize = 16.dp)
        IconButton(Lucide.Trash2, stringResource(Res.string.dict3_notes_delete), onDelete, iconSize = 16.dp)
    }
}

@Composable
private fun Dictation3SavedPromptCard(saved: VoicePrompt, onOpen: () -> Unit, onDelete: () -> Unit) {
    val shape = RoundedCornerShape(Theme[radii][radiusMedium])
    Row(
        Modifier.fillMaxWidth().background(Theme[colors][surface], shape).border(1.dp, Theme[colors][stroke], shape).clickable(onClick = onOpen).padding(10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(saved.text, Modifier.weight(1f), style = Theme[typography][bodySmall], color = Theme[colors][text], maxLines = 3, overflow = TextOverflow.Ellipsis)
        IconButton(Lucide.Trash2, stringResource(Res.string.dict3_notes_delete), onDelete, iconSize = 16.dp)
    }
}

/** The prompt builder: the notes put together, to edit, preview as it will go, save, or run in a new chat. */
@Composable
private fun Dictation3PromptBuilder(
    prompt: androidx.compose.foundation.text.input.TextFieldState,
    onSave: () -> Unit,
    onRun: () -> Unit,
) {
    var preview by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(Theme[radii][radiusMedium])
    Column(Modifier.fillMaxSize().padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        if (preview) {
            Column(Modifier.weight(1f).fillMaxWidth().background(Theme[colors][surface], shape).border(1.dp, Theme[colors][stroke], shape).padding(12.dp)) {
                Text(prompt.text.toString(), style = Theme[typography][body], color = Theme[colors][text])
            }
        } else {
            TextField(prompt, Modifier.weight(1f).fillMaxWidth(), placeholder = stringResource(Res.string.dict3_builder_placeholder), singleLine = false)
        }
        Row(Modifier.fillMaxWidth().padding(bottom = 10.dp), horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End)) {
            Button(stringResource(if (preview) Res.string.dict3_builder_edit else Res.string.dict3_builder_preview), onClick = { preview = !preview }, variant = ButtonVariant.Ghost, size = ButtonSize.Small)
            Button(stringResource(Res.string.dict3_builder_save), onClick = onSave, enabled = prompt.text.isNotBlank(), variant = ButtonVariant.Secondary, size = ButtonSize.Small)
            Button(stringResource(Res.string.dict3_builder_run), onClick = onRun, enabled = prompt.text.isNotBlank(), size = ButtonSize.Small)
        }
    }
}

/** The longest note recording: five minutes. */
private const val NOTE_MAX_MS = 300_000L

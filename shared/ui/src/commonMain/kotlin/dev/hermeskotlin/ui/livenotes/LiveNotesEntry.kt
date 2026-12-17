package dev.hermeskotlin.ui.livenotes

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.NotebookPen
import dev.hermeskotlin.core.chat.ChatLinks
import dev.hermeskotlin.core.connection.GatewayConnection
import dev.hermeskotlin.core.gateway.GatewayUrl
import dev.hermeskotlin.core.livenotes.GatewayLiveNotesBackend
import dev.hermeskotlin.core.livenotes.LiveNotes
import dev.hermeskotlin.core.livenotes.LiveNotesCardType
import dev.hermeskotlin.core.livenotes.LiveNotesHeadings
import dev.hermeskotlin.core.livenotes.LiveNotesProblem
import dev.hermeskotlin.core.livenotes.LiveNotesState
import dev.hermeskotlin.core.livenotes.liveNotesMarkdown
import dev.hermeskotlin.core.settings.SettingsStore
import dev.hermeskotlin.core.voice.AudioApi
import dev.hermeskotlin.designsystem.components.SheetAction
import dev.hermeskotlin.ui.components.localMoment
import dev.hermeskotlin.ui.resources.*
import org.jetbrains.compose.resources.stringResource
import org.koin.mp.KoinPlatform

/** Whether the Live notes page is open; the chat menu opens it, the notification's tap too. */
@Stable
internal class LiveNotesPanel {
    var open by mutableStateOf(false)
}

@Composable
internal fun rememberLiveNotesPanel(): LiveNotesPanel = remember { LiveNotesPanel() }

/** The app's Live notes, where the app has one (a host test's partial graph has none). */
internal fun liveNotesOrNull(): LiveNotes? = runCatching { KoinPlatform.getKoinOrNull()?.getOrNull<LiveNotes>() }.getOrNull()

/** The chat menu's row: Live notes, with "listening" while it is. [dismiss] closes the menu first. */
@Composable
internal fun LiveNotesMenuAction(panel: LiveNotesPanel, dismiss: () -> Unit) {
    val notes = remember { liveNotesOrNull() } ?: return
    val listening = notes.state.collectAsState().value.listening
    SheetAction(
        stringResource(if (listening) Res.string.port2_live_notes_menu_listening else Res.string.port2_live_notes_menu),
        Lucide.NotebookPen,
        {
            dismiss()
            panel.open = true
        },
    )
}

/** The Live notes page over the app, for [gateway] and [profile] (the ones the notes are taken with when started). */
@Composable
internal fun LiveNotesOverlay(panel: LiveNotesPanel, gateway: GatewayUrl, profile: String?) {
    val koin = remember { runCatching { KoinPlatform.getKoinOrNull() }.getOrNull() }
    val notes = remember(koin) { koin?.getOrNull<LiveNotes>() } ?: return
    // The notification was tapped: the page shows.
    val asked = notes.state.collectAsState().value.showRequests
    LaunchedEffect(asked) { if (asked > 0) panel.open = true }
    if (!panel.open) return
    val audio = remember(koin) { koin?.getOrNull<AudioApi>() }
    val connection = remember(koin) { koin?.getOrNull<GatewayConnection>() }
    LiveNotesPage(
        notes = notes,
        backend = { if (audio != null && connection != null) GatewayLiveNotesBackend(audio, connection, gateway, profile) else null },
        settings = remember(koin) { koin?.getOrNull<SettingsStore>() },
        links = remember(koin) { koin?.getOrNull<ChatLinks>() },
        onDismiss = { panel.open = false },
    )
}

/** The words the export and the page use, in the app's language. */
internal class LiveNotesTexts(val headings: LiveNotesHeadings, val fileStem: String)

@Composable
internal fun liveNotesTexts(): LiveNotesTexts {
    val types = LiveNotesCardType.entries.associateWith { liveNotesTypeHeading(it) }
    val minutes = stringResource(Res.string.port2_live_notes_minutes, MINUTES_MARK)
    return LiveNotesTexts(
        LiveNotesHeadings(
            title = stringResource(Res.string.port2_live_notes_title),
            summary = stringResource(Res.string.port2_live_notes_tab_outline),
            examPoints = stringResource(Res.string.port2_live_notes_heading_key_points),
            insights = stringResource(Res.string.port2_live_notes_tab_insights),
            transcript = stringResource(Res.string.port2_live_notes_tab_transcript),
            minutes = { n -> minutes.replace(MINUTES_MARK, n.toString()) },
            type = { types.getValue(it) },
        ),
        fileStem = "live-notes",
    )
}

/** The notes as a Markdown file: its name and bytes. */
internal fun liveNotesFile(state: LiveNotesState, texts: LiveNotesTexts, now: Long = state.since ?: state.begunAt ?: 0): Pair<String, ByteArray> {
    val begun = state.begunAt?.let(::localMoment)
    val stamp = begun?.let { "${it.year}-${two(it.month)}-${two(it.day)} ${two(it.hour)}:${two(it.minute)}" }.orEmpty()
    val markdown = liveNotesMarkdown(state.doc, stamp.ifEmpty { texts.headings.title }, state.listened(now) / 1_000, texts.headings)
    val name = texts.fileStem + (begun?.let { "-${it.year}${two(it.month)}${two(it.day)}-${two(it.hour)}${two(it.minute)}" }.orEmpty()) + ".md"
    return name to markdown.encodeToByteArray()
}

private fun two(n: Int) = n.toString().padStart(2, '0')

/** Stands for the number of minutes in the catalogue's words, filled in for each export. */
private const val MINUTES_MARK = "\u2063#\u2063"

/** What the page's header says: idle, listening for how long, finishing, or stopped. */
@Composable
internal fun liveNotesStatus(state: LiveNotesState, now: Long): String {
    val elapsed = liveNotesElapsed(state.listened(now))
    return when {
        state.listening -> stringResource(Res.string.port2_live_notes_status_listening, elapsed)
        state.finishing -> stringResource(Res.string.port2_live_notes_status_finishing)
        state.doc.empty -> stringResource(Res.string.port2_live_notes_status_idle)
        else -> stringResource(Res.string.port2_live_notes_status_stopped, elapsed)
    }
}

/** h:mm:ss or m:ss. */
internal fun liveNotesElapsed(ms: Long): String {
    val seconds = ms / 1_000
    val h = seconds / 3_600
    val m = (seconds % 3_600) / 60
    val s = seconds % 60
    return if (h > 0) "$h:${m.toString().padStart(2, '0')}:${s.toString().padStart(2, '0')}" else "$m:${s.toString().padStart(2, '0')}"
}

@Composable
internal fun liveNotesProblemText(problem: LiveNotesProblem): String = stringResource(
    when (problem) {
        LiveNotesProblem.Microphone -> Res.string.port2_live_notes_problem_microphone
        LiveNotesProblem.Transcription -> Res.string.port2_live_notes_problem_transcription
        LiveNotesProblem.Model -> Res.string.port2_live_notes_problem_model
    },
)

@Composable
internal fun liveNotesTypeLabel(type: LiveNotesCardType): String = stringResource(
    when (type) {
        LiveNotesCardType.Concept -> Res.string.port2_live_notes_card_concept
        LiveNotesCardType.Definition -> Res.string.port2_live_notes_card_definition
        LiveNotesCardType.ExamPoint -> Res.string.port2_live_notes_card_key_point
        LiveNotesCardType.Example -> Res.string.port2_live_notes_card_example
        LiveNotesCardType.Question -> Res.string.port2_live_notes_card_question
        LiveNotesCardType.Recap -> Res.string.port2_live_notes_card_recap
    },
)

@Composable
private fun liveNotesTypeHeading(type: LiveNotesCardType): String = stringResource(
    when (type) {
        LiveNotesCardType.Concept -> Res.string.port2_live_notes_heading_concepts
        LiveNotesCardType.Definition -> Res.string.port2_live_notes_heading_definitions
        LiveNotesCardType.ExamPoint -> Res.string.port2_live_notes_heading_key_points
        LiveNotesCardType.Example -> Res.string.port2_live_notes_heading_examples
        LiveNotesCardType.Question -> Res.string.port2_live_notes_heading_questions
        LiveNotesCardType.Recap -> Res.string.port2_live_notes_heading_recaps
    },
)

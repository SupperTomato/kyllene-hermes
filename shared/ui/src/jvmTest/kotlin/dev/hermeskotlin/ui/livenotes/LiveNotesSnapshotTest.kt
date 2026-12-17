package dev.hermeskotlin.ui.livenotes

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.ui.Modifier
import dev.hermeskotlin.core.livenotes.LiveNotesCard
import dev.hermeskotlin.core.livenotes.LiveNotesCardType
import dev.hermeskotlin.core.livenotes.LiveNotesDoc
import dev.hermeskotlin.core.livenotes.LiveNotesState
import dev.hermeskotlin.ui.magpie.magpieSnapshot
import kotlin.test.Test
import kotlin.test.assertTrue

/** Draws the Live notes page from sample notes (build/magpie-snapshots/live-notes-*.png), to look at. */
class LiveNotesSnapshotTest {
    private val doc = LiveNotesDoc(context = "Biology 101, first year")
        .withSentence("Today we look at photosynthesis, which turns light into chemical energy.")
        .withSentence("It happens in the chloroplast, and this will be on the exam.")
        .withCards(
            listOf(
                LiveNotesCard(LiveNotesCardType.Definition, "Photosynthesis turns light into chemical energy.", 1),
                LiveNotesCard(LiveNotesCardType.ExamPoint, "Where photosynthesis happens: the chloroplast.", 2),
                LiveNotesCard(LiveNotesCardType.Question, "Why do leaves look green?", 3),
            ),
            2,
        ).first
        .withOutline("- Photosynthesis\n  - light into chemical energy\n  - in the chloroplast", 2)

    private fun draw(name: String, state: LiveNotesState, tab: LiveNotesTab, dark: Boolean) = magpieSnapshot(name, 412, 860, dark) {
        Column(Modifier.fillMaxSize()) {
            LiveNotesView(
                state = state, now = 754_000, context = rememberTextFieldState(state.doc.context), cardSeconds = 15, problem = null,
                tab = tab, onTab = {}, onBack = {}, onStart = {}, onStop = {}, onCardSeconds = {}, onExport = {}, onCopy = {},
                onNewChat = {}, onClear = {},
            )
        }
    }

    @Test
    fun listening() {
        val file = draw("live-notes-listening", LiveNotesState(listening = true, since = 0, begunAt = 0, level = 0.4f, doc = doc), LiveNotesTab.Insights, dark = false)
        assertTrue(file.length() > 0)
    }

    @Test
    fun stoppedOutline() {
        val file = draw("live-notes-outline", LiveNotesState(listenedMs = 3_725_000, begunAt = 0, doc = doc), LiveNotesTab.Outline, dark = true)
        assertTrue(file.length() > 0)
    }

    @Test
    fun empty() {
        val file = draw("live-notes-empty", LiveNotesState(), LiveNotesTab.Insights, dark = false)
        assertTrue(file.length() > 0)
    }
}

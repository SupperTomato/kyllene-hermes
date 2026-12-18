package dev.hermeskotlin.ui.composer4

import androidx.compose.foundation.text.input.TextFieldState
import dev.hermeskotlin.ui.magpie.magpieLunaSnapshot
import kotlin.test.Test

/** The full-screen draft editor in Night and Dawn, at phone width and on the cover screen. Invented text. */
class Composer4EditorSnapshotsTest {
    private val draft = """
        Hi Hermes, a few things for the trip next week:

        1. Book the 08:40 train to the coast and a seat by the window.
        2. Find a quiet café near the station for Tuesday morning.
        3. Remind me on Monday evening to pack the charger and the blue notebook.

        Also, the hotel said check-in is from 15:00. If the train is late, ask them to hold the room.
    """.trimIndent()

    @Test
    fun theEditor() {
        for (dark in listOf(true, false)) {
            val mode = if (dark) "night" else "dawn"
            magpieLunaSnapshot("composer4-editor-$mode", 412, 760, dark) {
                Composer4DraftEditorPage(TextFieldState(draft), canSend = true, onDone = {}, onSend = {}, autoFocus = false)
            }
            magpieLunaSnapshot("composer4-editor-cover-$mode", 340, 350, dark) {
                Composer4DraftEditorPage(TextFieldState(draft), canSend = true, onDone = {}, onSend = {}, autoFocus = false)
            }
        }
    }
}

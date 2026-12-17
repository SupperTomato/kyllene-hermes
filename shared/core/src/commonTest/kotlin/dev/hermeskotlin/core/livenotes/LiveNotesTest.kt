package dev.hermeskotlin.core.livenotes

import dev.hermeskotlin.core.voice.Recording
import dev.hermeskotlin.core.voice.VoiceActivity
import dev.hermeskotlin.core.voice.VoiceRecorder
import dev.hermeskotlin.core.settings.InMemoryBlobFile
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class LiveNotesTest {

    private val lecture = "Photosynthesis turns light into chemical energy in the chloroplast. This will be on the exam, so remember it."

    @Test
    fun cardsAreAskedForOnlyOnceEnoughIsNewAndCarryTheContextOutlineAndRecentCards() {
        var doc = LiveNotesDoc(context = "Biology 101, first year, English").withSentence("Hello everyone.")
        assertNull(LiveNotesPrompts.cards(doc))
        doc = doc.withSentence(lecture)
        val ask = LiveNotesPrompts.cards(doc)!!
        assertEquals(2, ask.upTo)
        assertTrue(ask.input.startsWith("CONTEXT: Biology 101, first year, English\n"), ask.input)
        assertTrue("SUMMARY: (nothing yet)" in ask.input)
        assertTrue("RECENT_CARDS:\n(none)" in ask.input)
        assertTrue(ask.input.endsWith("NEW_TRANSCRIPT: Hello everyone. $lecture"), ask.input)
        // Taken in: nothing new until more is said.
        val (taken, fresh) = doc.withCards(listOf(LiveNotesCard(LiveNotesCardType.ExamPoint, "Photosynthesis happens in the chloroplast.", 1)), ask.upTo)
        assertEquals(1, fresh.size)
        assertNull(LiveNotesPrompts.cards(taken))
        val next = LiveNotesPrompts.cards(taken.withSentence(lecture))!!
        assertTrue("- exam_point: Photosynthesis happens in the chloroplast." in next.input, next.input)
        assertTrue(next.input.endsWith("NEW_TRANSCRIPT: $lecture"))
        // Hours the model couldn't be reached for: only the latest part goes.
        var unread = taken
        repeat(200) { unread = unread.withSentence(lecture) }
        val late = LiveNotesPrompts.cards(unread)!!
        assertTrue(late.input.substringAfter("NEW_TRANSCRIPT: ").length <= LiveNotesPrompts.MAX_NEW_CHARS + 1)
        assertEquals(unread.sentences.size, late.upTo)
    }

    @Test
    fun theModelsRepliesAreReadLooselyAndRepeatsDropped() {
        val reply = """
            ```json
            {"type":"definition","text":"Photosynthesis: light into chemical energy."}
            Here is another: {"type":"Exam point","text":"Remember where it happens."}
            {"type":"mystery","text":"An odd one."}
            not a card
            {"type":"question","text":""}
            {"type":"example","text":"A fourth is too many."}
            ```
        """.trimIndent()
        val cards = parseLiveNotesCards(reply, 5)
        assertEquals(listOf(LiveNotesCardType.Definition, LiveNotesCardType.ExamPoint, LiveNotesCardType.Concept), cards.map { it.type })
        assertTrue(parseLiveNotesCards("", 1).isEmpty())
        assertTrue(parseLiveNotesCards(null, 1).isEmpty())
        val long = parseLiveNotesCards("""{"type":"concept","text":"${"word ".repeat(80)}"}""", 1).single()
        assertTrue(long.text.length <= LiveNotesPrompts.MAX_CARD_CHARS && long.text.endsWith("…"))

        val doc = LiveNotesDoc().withCards(cards, 1).first
        val (_, fresh) = doc.withCards(
            listOf(
                LiveNotesCard(LiveNotesCardType.Concept, "photosynthesis: light into chemical energy.", 9),
                LiveNotesCard(LiveNotesCardType.Concept, "Remember where photosynthesis happens.", 9),
                LiveNotesCard(LiveNotesCardType.Question, "Why is the leaf green?", 9),
            ),
            2,
        )
        assertEquals(listOf("Why is the leaf green?"), fresh.map { it.text })
    }

    @Test
    fun theNotesExportAsOneMarkdownNote() {
        val doc = LiveNotesDoc(context = "Biology 101", outline = "- Photosynthesis\n  - chloroplast")
            .withSentence("First.").withSentence("Second.")
            .withCards(
                listOf(
                    LiveNotesCard(LiveNotesCardType.ExamPoint, "It happens in the chloroplast.", 1),
                    LiveNotesCard(LiveNotesCardType.Definition, "Light into chemical energy.", 1),
                ),
                2,
            ).first
        val markdown = liveNotesMarkdown(doc, "2026-12-17 09:00", 125)
        assertEquals(
            """
            # Biology 101

            *2026-12-17 09:00 · 2 min*

            ## Summary

            - Photosynthesis
              - chloroplast

            ## Key points

            - It happens in the chloroplast.

            ## Insights

            ### Definitions

            - Light into chemical energy.

            ## Transcript

            First. Second.

            """.trimIndent(),
            markdown,
        )
        assertEquals("- a", liveNotesOutline("```markdown\n- a\n```"))
    }

    /** A microphone that hands over what the test says, a stretch at a time, until it's finished. */
    private class Microphone : VoiceRecorder {
        val stretches = Channel<Recording>(Channel.UNLIMITED)
        var activity: VoiceActivity? = null
        var focusHeld = 0
        var finished = CompletableDeferred<Unit>()
        override suspend fun record(activity: VoiceActivity, onLevel: (Float) -> Unit, onSpeech: () -> Unit): Recording {
            this.activity = activity
            onLevel(0.4f)
            return kotlinx.coroutines.selects.select {
                stretches.onReceive { it }
                finished.onAwait { Recording(ByteArray(32_000), "audio/wav", heardSpeech = true).also { finished = CompletableDeferred() } }
            }
        }

        override fun holdAudioFocus(): () -> Unit {
            focusHeld++
            return { focusHeld-- }
        }

        override fun finish() {
            finished.complete(Unit)
        }

        fun say(words: String) {
            stretches.trySend(Recording(words.encodeToByteArray().copyOf(32_000), "audio/wav", heardSpeech = true))
        }
    }

    private class Backend : LiveNotesBackend {
        val asked = mutableListOf<LiveNotesAsk>()
        var failTranscription = false
        override suspend fun transcribe(recording: Recording): String {
            if (failTranscription) error("offline")
            return recording.bytes.decodeToString().trimEnd('\u0000').ifEmpty { "The last words." }
        }

        override suspend fun ask(ask: LiveNotesAsk, maxTokens: Int): String? {
            asked += ask
            return if (ask.instructions == LiveNotesPrompts.CARDS_INSTRUCTIONS) {
                """{"type":"concept","text":"Card ${asked.size}."}"""
            } else {
                "- Outline ${asked.size}"
            }
        }
    }

    private class Keeper : LiveNotesKeepAlive {
        var held = 0
        var stop: (() -> Unit)? = null
        override fun hold(onStop: () -> Unit): Boolean {
            held++
            stop = onStop
            return true
        }

        override fun release() {
            held--
            stop = null
        }
    }

    @Test
    fun itListensUntilStoppedWritingDownEachStretchAndMakingCardsAndTheOutline() = runTest {
        val microphone = Microphone()
        val backend = Backend()
        val keeper = Keeper()
        val notes = LiveNotes(backgroundScope, microphone, { keeper }, clock = { testScheduler.currentTime })
        // Nothing is asked of the gateway before Start.
        assertTrue(backend.asked.isEmpty())
        assertTrue(notes.start(backend, cardSeconds = 10))
        assertFalse(notes.start(backend))
        assertEquals(1, keeper.held)
        microphone.say(lecture)
        notes.state.first { it.doc.sentences.size == 1 }
        assertEquals(0L, microphone.activity!!.idleMs)
        assertEquals(1, microphone.focusHeld)
        // The cards come on the timer, once enough is new.
        notes.state.first { it.doc.cards.isNotEmpty() }
        assertEquals("Card 1.", notes.state.value.doc.cards.single().text)
        microphone.say(lecture)
        notes.state.first { it.doc.sentences.size == 2 }
        // The outline after its first wait.
        notes.state.first { it.doc.outline.isNotEmpty() }

        // The notification's Stop: the stretch being recorded is kept, and the last cards made.
        keeper.stop!!()
        notes.state.first { !it.busy }
        val done = notes.state.value
        assertEquals("The last words.", done.doc.sentences.last())
        assertEquals(0, keeper.held)
        assertEquals(0, microphone.focusHeld)
        assertNull(done.since)
        assertTrue(done.listenedMs > 0)
        assertNull(done.problem)
    }

    @Test
    fun whatCouldNotBeWrittenDownIsSaidAndClearKeepsTheContext() = runTest {
        val microphone = Microphone()
        val backend = Backend().apply { failTranscription = true }
        val notes = LiveNotes(backgroundScope, microphone, clock = { testScheduler.currentTime })
        notes.setContext("Weekly sync")
        notes.start(backend)
        microphone.say("Some words")
        notes.state.first { it.problem == LiveNotesProblem.Transcription }
        // Not while listening.
        notes.clear()
        notes.stop()
        notes.state.first { !it.busy }
        notes.clear()
        assertEquals(LiveNotesDoc(context = "Weekly sync"), notes.state.value.doc)
        assertNull(notes.state.value.begunAt)
    }

    @Test
    fun aMicrophoneThatFailsEndsTheListeningAndSaysSo() = runTest {
        val broken = object : VoiceRecorder {
            override suspend fun record(activity: VoiceActivity, onLevel: (Float) -> Unit, onSpeech: () -> Unit): Recording = error("No microphone")
            override fun finish() = Unit
        }
        val keeper = Keeper()
        val notes = LiveNotes(backgroundScope, broken, { keeper }, clock = { testScheduler.currentTime })
        notes.start(Backend())
        val ended = notes.state.first { !it.busy && it.problem != null }
        assertEquals(LiveNotesProblem.Microphone, ended.problem)
        assertEquals(0, keeper.held)
        // It can start again.
        assertTrue(notes.start(Backend()))
    }

    @Test
    fun aVoiceChatTakesTheMicrophoneAndTheNotesGoOnAfterItWithTheGapMarked() = runTest {
        val microphone = Microphone()
        val notes = LiveNotes(backgroundScope, microphone, clock = { testScheduler.currentTime })
        notes.start(Backend())
        microphone.say(lecture)
        notes.state.first { it.doc.sentences.size == 1 }
        val chat = Any()
        LiveNotesMic.claim(chat)
        try {
            // The stretch being recorded is kept, and it waits.
            notes.state.first { it.pausedForCall && it.doc.sentences.size == 2 }
            assertEquals("The last words.", notes.state.value.doc.sentences.last())
            assertTrue(notes.state.value.listening)
            delay(125_000)
            assertTrue(notes.state.value.pausedForCall)
        } finally {
            LiveNotesMic.release(chat)
        }
        notes.state.first { !it.pausedForCall }
        assertEquals("⏸ 2:05", notes.state.value.doc.sentences.last())
        // Listening again.
        microphone.say("Back to the lecture.")
        notes.state.first { it.doc.sentences.last() == "Back to the lecture." }
        notes.stop()
        notes.state.first { !it.busy }
    }

    @Test
    fun theNotesAreKeptOnTheDeviceUntilClearedAndComeBackAfterARestart() = runTest {
        val file = InMemoryBlobFile()
        val microphone = Microphone()
        val notes = LiveNotes(backgroundScope, microphone, clock = { testScheduler.currentTime }, store = LiveNotesStore(file))
        notes.setContext("Biology 101")
        notes.start(Backend())
        microphone.say(lecture)
        notes.state.first { it.doc.sentences.size == 1 }
        notes.stop()
        notes.state.first { !it.busy }
        delay(5_000)
        assertTrue(lecture in file.bytes!!.decodeToString())

        // The app was closed: the notes come back.
        val again = LiveNotes(backgroundScope, Microphone(), clock = { testScheduler.currentTime }, store = LiveNotesStore(file))
        again.state.first { it.doc.sentences.isNotEmpty() }
        assertEquals(notes.state.value.doc.sentences, again.state.value.doc.sentences)
        assertEquals(notes.state.value.doc.cards, again.state.value.doc.cards)
        assertEquals("Biology 101", again.state.value.doc.context)
        assertEquals(notes.state.value.listenedMs, again.state.value.listenedMs)

        // Cleared: gone from the device.
        again.clear()
        delay(5_000)
        assertNull(file.bytes)
    }
}

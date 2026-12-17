package dev.hermeskotlin.ui.voice

import dev.hermeskotlin.core.chat.ChatState
import dev.hermeskotlin.core.chat.SendOutcome
import dev.hermeskotlin.core.settings.LiveCalls3Settings
import dev.hermeskotlin.core.settings.RunningSend
import dev.hermeskotlin.core.voice.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Live calls, round 3: the pure parts (cap, summary, captions, standby, still-there, tasks, music, record, preflight). */
class LiveCalls3Test {

    @Test
    fun theCapWarnsAMinuteBeforeAndThenHangsUpOnce() {
        var t = 0L
        val cap = LiveCallCap(10 * 60_000L, { t })
        assertEquals(LiveCallCap.Step.None, cap.tick())
        cap.start()
        t = 8 * 60_000L
        assertEquals(LiveCallCap.Step.None, cap.tick())
        t = 9 * 60_000L
        assertEquals(LiveCallCap.Step.Warn, cap.tick())
        assertEquals(LiveCallCap.Step.None, cap.tick())
        t = 10 * 60_000L
        assertEquals(LiveCallCap.Step.HangUp, cap.tick())
        assertEquals(LiveCallCap.Step.None, cap.tick())
        // Off: never.
        val off = LiveCallCap(0, { t }).apply { start() }
        t = Long.MAX_VALUE / 2
        assertEquals(LiveCallCap.Step.None, off.tick())
    }

    @Test
    fun theSummaryCostsBilledSecondsWhenKnownElseTheTimeOffStandby() {
        val billed = LiveCallSummary(durationMs = 600_000, engine = "gpt-live", reason = LiveCallEndReason.You, usdPerMinute = 0.05, voiceSeconds = 120.0)
        assertEquals(0.10, billed.costUsd, 1e-9)
        val timed = LiveCallSummary(durationMs = 600_000, engine = "gpt-live", reason = LiveCallEndReason.Cap, usdPerMinute = 0.05, standbyMs = 240_000)
        assertEquals(0.30, timed.costUsd, 1e-9)
        assertEquals(0.08, liveEngineUsdPerMinute("grok-live"))
        assertEquals(0.05, liveEngineUsdPerMinute("gpt-live"))
        assertEquals("4:12", liveCallClock(252_000))
        assertEquals("1:02:03", liveCallClock(3_723_000))
        assertEquals("0:00", liveCallClock(-5))
    }

    @Test
    fun withoutSettingsACallBehavesAsBeforeRoundThree() {
        val none = (null as LiveCalls3Settings?).forCall()
        assertEquals(0, none.capMinutes)
        assertEquals(RunningSend.StopAndSend, none.followUps)
        assertEquals(0, none.standbySeconds)
        assertFalse(none.linkSounds)
        // The app's defaults: a 30-minute cap, follow-ups steered, no standby (it never adds minutes).
        val app = LiveCalls3Settings().forCall()
        assertEquals(30, app.capMinutes)
        assertEquals(RunningSend.Steer, app.followUps)
        assertEquals(0, app.standbySeconds)
        assertFalse(LiveCalls3Settings().parallelTasks)
        assertFalse(LiveCalls3Settings().gapMusic)
        assertFalse(LiveCalls3Settings().keepInChat)
    }

    @Test
    fun captionsShowOnlyWhatTheAudioHasReachedAndACutLeavesTheRestUnsaid() {
        val timeline = LiveCaptionTimeline(msPerWeight = 10f)
        timeline.voice("Hello there. How are you today?")
        assertEquals(0, timeline.view()!!.revealed)
        timeline.tick(speaking = true, ms = 60)
        val early = timeline.view()!!
        assertTrue(early.revealed in 1 until early.text.length, "$early")
        // Whole words only.
        assertTrue(early.heard == "Hello" || early.heard.endsWith(" ") || early.heard.endsWith("there."), early.heard)
        // They talk over it: the rest is cut off.
        timeline.user()
        val cut = timeline.view()!!
        assertTrue(cut.cut)
        assertNotNull(cut.unsaid)
        assertEquals(cut.text, cut.heard + cut.unsaid)
        // The next words begin a new turn.
        timeline.voice("Sure.")
        assertEquals("Sure.", timeline.view()!!.text)
        assertFalse(timeline.view()!!.cut)
    }

    @Test
    fun aTurnThatWentQuietOnItsOwnShowsInFull() {
        val timeline = LiveCaptionTimeline(msPerWeight = 1000f, settleMs = 1_000)
        timeline.voice("A long sentence that the estimate is slow on.")
        timeline.tick(speaking = true, ms = 150)
        assertTrue(timeline.view()!!.revealed < timeline.view()!!.text.length)
        timeline.tick(speaking = false, ms = 1_000)
        val view = timeline.view()!!
        assertEquals(view.text.length, view.revealed)
        assertNull(view.unsaid)
        assertEquals("A long sentence that the estimate is slow on.", view.finishedSentences)
    }

    @Test
    fun theCurrentPhraseIsTheSentenceBeingSaid() {
        val caption = TimedCaption("It's sunny. Take a hat and", revealed = 26)
        assertEquals("Take a hat and", caption.currentPhrase)
        assertEquals("It's sunny.", caption.finishedSentences)
        assertEquals("It's sunny.", TimedCaption("It's sunny.", 11).currentPhrase)
    }

    @Test
    fun theNotificationLineFitsOneLineAtAWord() {
        assertEquals("Short line", liveCaptionFit("  Short\n line ", yours = false))
        val long = "The weather tomorrow is sunny in the morning with clouds coming in by the afternoon"
        val voice = liveCaptionFit(long, yours = false, max = 30)!!
        assertTrue(voice.length <= 30 && voice.endsWith("…") && long.startsWith(voice.dropLast(1)), voice)
        val mine = liveCaptionFit(long, yours = true, max = 30)!!
        assertTrue(mine.length <= 30 && mine.startsWith("… ") && long.endsWith(mine.drop(2)), mine)
        assertNull(liveCaptionFit("   ", yours = false))
        assertEquals(10, liveCaptionFit("a".repeat(40), yours = false, max = 10)!!.length)
    }

    @Test
    fun theNotificationShowsWhoIsSpeakingAndNothingWhenMutedOrOnAPhoneCall() {
        val speaking = VoiceChatState(VoicePhase.Speaking, live = true, calls3 = LiveCalls3View(voiceCaption = TimedCaption("Done. The build passed", 22)))
        assertEquals("The build passed", voiceCallCaption(speaking))
        val listening = VoiceChatState(VoicePhase.Listening, caption = "Clean the build", captionIsVoice = false)
        assertEquals("Clean the build", voiceCallCaption(listening))
        assertNull(voiceCallCaption(listening.copy(muted = true)))
        assertNull(voiceCallCaption(speaking.copy(calls3 = speaking.calls3.copy(otherCall = true))))
        assertNull(voiceCallCaption(VoiceChatState(VoicePhase.Thinking)))
    }

    @Test
    fun standbyComesOnlyAfterAQuietStretchWhileHermesWorks() {
        var t = 0L
        val standby = LiveStandby(10_000, { t })
        fun look(speaking: Boolean = false, mic: Float = 0f, working: Boolean = true, asking: Boolean = false) =
            standby.sample(speaking, mic, working, asking, linked = true)
        assertFalse(look())
        t = 9_000
        assertFalse(look())
        // Someone spoke: it starts over.
        assertFalse(look(mic = 0.3f))
        t = 18_000
        assertFalse(look())
        t = 28_000
        assertTrue(look())
        // Not while nothing works, or a question waits.
        t = 100_000
        assertFalse(look(working = false))
        assertFalse(look(asking = true))
        // Woken, it stays up a while.
        standby.woke()
        t = 105_000
        assertFalse(look())
        t = 116_000
        assertTrue(look())
        assertFalse(LiveStandby(0, { t }).sample(false, 0f, true, false, true))
    }

    @Test
    fun theNewSessionAfterStandbyHearsWhyItIsBack() {
        assertTrue("\"what's the time\"" in liveStandbyNote("what's the time", LiveWake.Speech))
        assertTrue("say it again" in liveStandbyNote(null, LiveWake.Speech))
        assertTrue("result follows" in liveStandbyNote(null, LiveWake.Result))
        assertTrue("tapped" in liveStandbyNote(null, LiveWake.Tap))
        assertTrue("(a)" in liveStandbyNote("[a]", LiveWake.Speech))
    }

    @Test
    fun theStillThereCheckGivesUpOnlyAfterItsOwnQuiet() {
        var t = 0L
        val check = LiveStillThere(10, { t })
        assertTrue(check.enabled)
        assertFalse(check.sample(false, 0f, false, false, true))
        check.ask()
        t = 5_000
        assertFalse(check.sample(false, 0f, false, false, true))
        // Hermes working holds it.
        t = 20_000
        assertFalse(check.sample(false, 0f, false, true, true))
        // They answered.
        check.heard()
        assertFalse(check.asked)
        check.ask()
        // Hermes done: the quiet counts from here.
        assertFalse(check.sample(false, 0f, false, false, true))
        t = 31_000
        assertTrue(check.sample(false, 0f, false, false, true))
        assertTrue(check.leaving)
        assertFalse(check.sample(false, 0f, false, false, true))
        assertFalse(LiveStillThere(0, { t }).enabled)
    }

    @Test
    fun spokenRequestsAboutTasksAreReadFromTheWords() {
        val names = listOf("weather in Paris", "flight prices to Tokyo")
        assertEquals(LiveTaskIntent.New, liveTaskIntent("what's running", emptyList()))
        assertEquals(LiveTaskIntent.List, liveTaskIntent("What's running?", names))
        assertEquals(LiveTaskIntent.List, liveTaskIntent("Which tasks are there", names))
        assertEquals(LiveTaskIntent.Check("flight prices to Tokyo"), liveTaskIntent("How's the Tokyo flight thing going?", names))
        assertEquals(LiveTaskIntent.Cancel("weather in Paris"), liveTaskIntent("Cancel the Paris weather", names))
        assertEquals(LiveTaskIntent.CancelAll, liveTaskIntent("Stop everything", names))
        assertEquals(LiveTaskIntent.New, liveTaskIntent("Book a table for two tonight", names))
        // "Stop" with nothing that names a task isn't a cancel.
        assertEquals(LiveTaskIntent.New, liveTaskIntent("stop at the bakery on the way", names))
    }

    @Test
    fun tasksAreNamedByWhatTheyAreAboutNeverByNumber() {
        assertEquals("weather in Paris tomorrow", LiveTaskNames.fromRequest("Can you check the weather in Paris tomorrow?"))
        assertEquals("flight prices to Tokyo", LiveTaskNames.fromRequest("Look up flight prices to Tokyo for March"))
        assertNull(LiveTaskNames.tidy("Task 2"))
        assertEquals("weather in Paris again", LiveTaskNames.unique("weather in Paris", listOf("Weather in Paris")))
        assertEquals("weather in Paris again 3", LiveTaskNames.unique("weather in Paris", listOf("weather in Paris", "weather in Paris again")))
        assertTrue(LiveTaskNames.fromRequest("x".repeat(80)).length <= LiveTaskNames.MAX_NAME)
    }

    private class FakeTaskChat : LiveTaskChat {
        override val state = MutableStateFlow(ChatState())
        val sent = mutableListOf<String>()
        val steered = mutableListOf<String>()
        var stopped = 0
        var closed = false
        override suspend fun send(text: String, context: String): SendOutcome {
            sent += text
            state.value = state.value.copy(running = true)
            return SendOutcome.Sent
        }

        override suspend fun steer(text: String): SendOutcome {
            steered += text
            return SendOutcome.Sent
        }

        override suspend fun stop() {
            stopped++
            state.value = state.value.copy(running = false)
        }

        override fun close() {
            closed = true
        }
    }

    private class Voice : LiveTaskVoice {
        val said = mutableListOf<String>()
        val tones = mutableListOf<LiveTaskTone>()
        override fun commentary(delegationId: String?, text: String) {
            said += text
        }

        override fun progress(delegationId: String?, text: String) = Unit
        override fun tone(tone: LiveTaskTone) {
            tones += tone
        }
    }

    @Test
    fun eachRequestIsATaskOfItsOwnAndCanBeListedFollowedUpAndCancelled() = runTest {
        val chats = mutableListOf<FakeTaskChat>()
        var t = 0L
        val desk = LiveTaskDesk(open = { FakeTaskChat().also(chats::add) }, now = { t })
        val voice = Voice()
        desk.handle(backgroundScope, "d1", "Check the weather in Paris", "", voice)
        desk.handle(backgroundScope, "d2", "Look up flight prices to Tokyo", "", voice)
        testScheduler.runCurrent()
        assertEquals(2, chats.size)
        assertEquals(listOf("Check the weather in Paris"), chats[0].sent)
        assertEquals(listOf(LiveTaskTone.Started, LiveTaskTone.Started), voice.tones)
        assertEquals(listOf(true, true), desk.views.map { it.running })
        assertTrue(desk.working)

        desk.handle(backgroundScope, "d3", "What's running?", "", voice)
        assertTrue("\"weather in Paris\"" in voice.said.last() && "\"flight prices to Tokyo\"" in voice.said.last(), voice.said.last())

        // A follow-up that names a running task is steered into it, not a new task.
        desk.handle(backgroundScope, "d4", "For the Tokyo flight, only nonstop", "", voice)
        testScheduler.runCurrent()
        assertEquals(listOf("For the Tokyo flight, only nonstop"), chats[1].steered)
        assertEquals(2, chats.size)

        desk.handle(backgroundScope, "d5", "Cancel the Paris weather", "", voice)
        testScheduler.runCurrent()
        assertEquals(1, chats[0].stopped)
        assertEquals(listOf(false, true), desk.views.map { it.running })

        desk.close()
        assertTrue(chats.all { it.closed })
    }

    @Test
    fun resultsWaitForAQuietMomentAndComeOneAtATime() = runTest {
        val chat = FakeTaskChat()
        var t = 0L
        val desk = LiveTaskDesk(open = { chat }, now = { t }, quietMs = 1_000)
        val voice = Voice()
        desk.handle(backgroundScope, "d1", "Check the weather in Paris", "", voice)
        testScheduler.runCurrent()
        chat.state.value = chat.state.value.copy(
            running = false,
            messages = listOf(dev.hermeskotlin.core.chat.ChatMessage.Assistant(key = "a1", text = "Sunny, 22 degrees.")),
        )
        testScheduler.runCurrent()
        assertTrue(desk.hasResults)
        assertEquals(LiveTaskTone.Result, voice.tones.last())
        // Someone is speaking: it waits.
        t = 5_000
        assertNull(desk.release(speaking = true, micLevel = 0f))
        t = 5_500
        assertNull(desk.release(speaking = false, micLevel = 0f))
        t = 6_100
        val result = desk.release(speaking = false, micLevel = 0f)
        assertNotNull(result)
        assertTrue("weather in Paris" in result && "Sunny, 22 degrees." in result, result)
        assertFalse(desk.hasResults)
        assertFalse(desk.working)
    }

    @Test
    fun musicPausesForTalkAndComesBackWhileHermesWorks() {
        val policy = GapMusicPolicy()
        assertEquals(GapFocusMode.Hold, policy.update(GapSignals(userSpeaking = true), 0))
        // Pending but too soon after speech.
        assertEquals(GapFocusMode.Hold, policy.update(GapSignals(delegationPending = true, headset = true), 1_000))
        assertEquals(GapFocusMode.Release, policy.update(GapSignals(delegationPending = true, headset = true), 1_600))
        // Nothing pending any more: it stays let go a while, then holds again.
        assertEquals(GapFocusMode.Release, policy.update(GapSignals(headset = true), 3_000))
        assertEquals(GapFocusMode.Hold, policy.update(GapSignals(headset = true), 6_000))
        // On the speaker it's only ducked.
        val speaker = GapMusicPolicy()
        assertEquals(GapFocusMode.Duck, speaker.update(GapSignals(delegationPending = true), 2_000))
        // Speech takes it back at once; a phone call lets go of everything.
        assertEquals(GapFocusMode.Hold, speaker.update(GapSignals(remoteSpeaking = true), 2_100))
        assertEquals(GapFocusMode.Release, speaker.update(GapSignals(suspended = true, userSpeaking = true), 2_200))
    }

    @Test
    fun aCallsRecordReadsBackAndFramesItsTurns() {
        val fragments = listOf(
            LiveFragment(LiveFragment.Speaker.User, "Turn right ", 0, 0),
            LiveFragment(LiveFragment.Speaker.User, "at the bridge", 0, 0),
            LiveFragment(LiveFragment.Speaker.Assistant, "Okay, right at the bridge.", 0, 0),
        )
        val text = liveCallRecordText(252_000, 1_800_000_000, fragments)!!
        assertTrue(isLiveCallRecord(text))
        val record = parseLiveCallRecord(text)!!
        assertEquals(252_000, record.durationMs)
        assertEquals(1_800_000_000, record.startedAt)
        assertEquals(
            listOf(LiveFragment.Speaker.User to "Turn right at the bridge", LiveFragment.Speaker.Assistant to "Okay, right at the bridge."),
            record.lines,
        )
        // Only the voice talking: nothing to keep.
        assertNull(liveCallRecordText(1_000, 0, listOf(LiveFragment(LiveFragment.Speaker.Assistant, "Hello?", 0, 0))))
        assertNull(parseLiveCallRecord("Just a message"))
        // Long calls keep their newest words.
        val long = liveCallRecordText(1_000, 0, List(2_000) { LiveFragment(if (it % 2 == 0) LiveFragment.Speaker.User else LiveFragment.Speaker.Assistant, "words $it", 0, 0) })!!
        assertTrue(long.length < 13_000 && "words 1999" in long && "words 0\n" !in long)
    }

    @Test
    fun theMarkersFrameTheTurnsMadeInACall() {
        val messages = listOf(
            dev.hermeskotlin.core.chat.ChatMessage.User(key = "u0", text = "Before", timestamp = 900.0),
            dev.hermeskotlin.core.chat.ChatMessage.User(key = "u1", text = "In the call", timestamp = 1_010.0),
            dev.hermeskotlin.core.chat.ChatMessage.Assistant(key = "a1", text = "Answer", timestamp = 1_020.0),
            dev.hermeskotlin.core.chat.ChatMessage.User(key = "u2", text = "After", timestamp = 2_000.0),
        )
        val marks = liveCallMarks(messages, listOf(LiveCallSpan(1_000, 1_252)))
        assertEquals(mapOf(1 to 252_000L), marks.starts)
        assertEquals(mapOf(2 to 252_000L), marks.ends)
        assertTrue(liveCallMarks(messages, emptyList()).starts.isEmpty())
    }

    @Test
    fun whatIsBetterSeenThanHeardIsPickedOutOfTheReplies() {
        val visuals = liveCallVisuals(
            listOf(
                "Here it is:\n\n| City | Temp |\n|---|---|\n| Paris | 22 |\n\nAnd code:\n```\nprint(1)\n```\nSee [the forecast](https://example.com/paris) or https://example.org/x",
            ),
        )
        assertEquals(listOf("| City | Temp |\n|---|---|\n| Paris | 22 |", "print(1)"), visuals.blocks)
        assertEquals(listOf("the forecast" to "https://example.com/paris", "example.org" to "https://example.org/x"), visuals.links)
        assertTrue(liveCallVisuals(listOf("Just words.")).empty)
    }

    private class Checks(val agent: Boolean = true, val hears: Boolean = true, val speaks: Boolean = true) : VoicePreflightChecks {
        val asked = mutableListOf<String>()
        override suspend fun agent() = agent.also { asked += "agent" }
        override suspend fun hears() = hears.also { asked += "hears" }
        override suspend fun speaks() = speaks.also { asked += "speaks" }
    }

    @Test
    fun thePreflightNamesTheFirstPartThatFails() = runTest {
        assertNull(voicePreflight(Checks(), deviceVoice = false))
        val noStt = Checks(hears = false)
        assertEquals(VoicePreflightPart.SpeechToText, voicePreflight(noStt, deviceVoice = false))
        assertEquals(listOf("agent", "hears"), noStt.asked)
        assertEquals(VoicePreflightPart.Agent, voicePreflight(Checks(agent = false, hears = false), deviceVoice = false))
        assertEquals(VoicePreflightPart.TextToSpeech, voicePreflight(Checks(speaks = false), deviceVoice = false))
        // The phone's own voice speaks: the gateway's isn't needed.
        assertNull(voicePreflight(Checks(speaks = false), deviceVoice = true))
        // One that hangs fails on its time limit.
        val hangs = object : VoicePreflightChecks {
            override suspend fun agent(): Boolean = kotlinx.coroutines.awaitCancellation()
            override suspend fun hears() = true
            override suspend fun speaks() = true
        }
        assertEquals(VoicePreflightPart.Agent, voicePreflight(hangs, deviceVoice = false, budgetMs = 1_000))
        assertEquals("hermes.example.ts.net", preflightServer(dev.hermeskotlin.core.gateway.GatewayUrl.parse("https://hermes.example.ts.net/x")))
        assertTrue(silentWav().size > 44)
    }

    @Test
    fun theLinksSoundsFallWhenItDropsAndRiseWhenItsBack() {
        val down = liveCallNotes(LiveCallSound.LinkDown)
        val back = liveCallNotes(LiveCallSound.LinkBack)
        assertEquals(down.sortedDescending(), down)
        assertEquals(back.sorted(), back)
        assertTrue(liveCallTone(LiveCallSound.LinkDown).size > liveCallTone(LiveCallSound.TaskStarted).size)
    }

    @Test
    fun theViewAfterAChatKeepsOnlyTheSummary() {
        val summary = LiveCallSummary(1_000, "gpt-live", LiveCallEndReason.Idle, 0.05)
        val after = LiveCalls3View(standby = true, otherCall = true, summary = summary, startedAt = 5).afterChat()
        assertEquals(LiveCalls3View(summary = summary), after)
    }
}

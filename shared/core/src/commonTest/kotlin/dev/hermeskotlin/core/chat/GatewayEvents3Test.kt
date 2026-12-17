package dev.hermeskotlin.core.chat

import dev.hermeskotlin.core.admin.GevConfigIssue
import dev.hermeskotlin.core.admin.GevHostPressure
import dev.hermeskotlin.core.admin.GevPressure
import dev.hermeskotlin.core.admin.GevPressureTrigger
import dev.hermeskotlin.core.admin.GevSeries
import dev.hermeskotlin.core.admin.gevWorstFirst
import dev.hermeskotlin.core.rpc.GatewayEvent
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.int
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** The gateway-events fold (GatewayEvents3.kt): pure state from events and resumes. */
class GatewayEvents3Test {

    private fun obj(json: String): JsonObject = Json.parseToJsonElement(json).jsonObject

    private fun ev(type: String, payload: String = "{}", session: String? = "rt1") = GatewayEvent(type, obj(payload), session, null)

    private fun ChatState.on(type: String, payload: String = "{}", at: Double = 1000.0) = reduce(ev(type, payload), at)

    private val running = ChatState().on("message.start", at = 1000.0)

    @Test
    fun theStallClockMovesWithTheTurnButNotWithSpinnerFrames() {
        assertEquals(1_000_000L, running.gev.lastActivityAtMillis)
        val delta = running.on("message.delta", """{"text":"Hi"}""", at = 1010.0)
        assertEquals(1_010_000L, delta.gev.lastActivityAtMillis)
        // The provider-wait line comes while the call hangs: it doesn't count as the turn moving.
        val waiting = delta.on("thinking.delta", """{"text":"⏳ still waiting on provider (60s)"}""", at = 1070.0)
        assertEquals(1_010_000L, waiting.gev.lastActivityAtMillis)
        assertEquals(95_000L, waiting.gevSilenceMillis(1_105_000L))
        val done = waiting.on("message.complete", """{"text":"Hi","status":"complete"}""", at = 1200.0)
        assertNull(done.gev.lastActivityAtMillis)
        assertNull(done.gevSilenceMillis(1_300_000L))
    }

    @Test
    fun aRunningToolOrAQuestionPausesTheStallClock() {
        val tool = running.on("tool.start", """{"tool_id":"t1","name":"terminal"}""", at = 1001.0)
        assertNull(tool.gevSilenceMillis(1_500_000L))
        val finished = tool.on("tool.complete", """{"tool_id":"t1","summary":"ok"}""", at = 1300.0)
        assertEquals(10_000L, finished.gevSilenceMillis(1_310_000L))
        val asked = finished.copy(gev = finished.gev.copy(terminalReads = listOf(GevTerminalRead("srq-1"))))
        assertNull(asked.gevSilenceMillis(1_900_000L))
    }

    @Test
    fun mixtureOfAgentsProgressFillsTheWorkingLineAndClearsWithTheTurn() {
        val progress = running.on("moa.progress", """{"label":"moa","refs_done":1,"refs_total":3}""")
        assertEquals(1, progress.gev.moa?.refsDone)
        assertEquals(3, progress.gev.moa?.refsTotal)
        assertFalse(progress.gev.moa!!.aggregating)
        val ref = progress.on("moa.reference", """{"label":"model-a","text":"  An answer.  ","index":1,"count":3}""")
        assertEquals(listOf(GevMoaReference("model-a", "An answer.", 1, 3)), ref.gev.moa?.references)
        val agg = ref.on("moa.aggregating", """{"aggregator":"model-z"}""")
        assertTrue(agg.gev.moa!!.aggregating)
        assertEquals("model-z", agg.gev.moa?.aggregator)
        assertEquals(1, agg.gev.moa?.references?.size)
        val phase = progress.on("moa.phase", """{"phase":"aggregator","refs_done":3,"refs_total":3,"aggregator":"z"}""")
        assertTrue(phase.gev.moa!!.aggregating)
        assertEquals(3, phase.gev.moa?.refsDone)
        assertNull(agg.on("message.complete", """{"text":"done"}""").gev.moa)
    }

    @Test
    fun processOutputStreamsAsPlainBoundedTextAndCloses() {
        val first = running.on("agent.terminal.output", """{"process_id":"proc_1","chunk":"\u001b[32mbuilding\u001b[0m\n"}""")
        assertEquals("building\n", first.gev.processes.single().tail)
        val progress = first.on("agent.terminal.output", """{"process_id":"proc_1","chunk":"10%\r50%\r100%\n"}""")
        assertEquals("building\n100%\n", progress.gev.processes.single().tail)
        assertEquals("100%", progress.gev.processes.single().lastLine)
        val big = progress.on("agent.terminal.output", """{"process_id":"proc_1","chunk":"${"x".repeat(5000)}"}""")
        assertEquals(GEV_PROCESS_TAIL, big.gev.processes.single().tail.length)
        val closed = big.on("terminal.close", """{"process_id":"proc_1"}""")
        assertTrue(closed.gev.processes.single().closed)
        // Many processes: closed ones are let go first.
        var many = closed
        for (i in 2..7) many = many.on("agent.terminal.output", """{"process_id":"proc_$i","chunk":"hi"}""")
        assertEquals((2..7).map { "proc_$it" }, many.gev.processes.map { it.processId })
    }

    @Test
    fun resumeProgressShowsWhileLoadingAndGoesWhenComplete() {
        val loading = running.on("session.resume_progress", """{"phase":"history","status":"loading"}""")
        assertEquals("loading", loading.gev.resumeProgress?.status)
        assertNull(loading.on("session.resume_progress", """{"phase":"history","status":"complete","message_count":4}""").gev.resumeProgress)
        val failed = loading.on("session.resume_progress", """{"phase":"history","status":"failed","message":"disk"}""")
        assertTrue(failed.gev.resumeProgress!!.failed)
        assertEquals("disk", failed.gev.resumeProgress?.message)
    }

    @Test
    fun aCredentialWarningShowsUntilALiveAgentReportsNone() {
        val warned = ChatState().on("session.info", """{"model":"m","credential_warning":"OPENAI_API_KEY was rejected (401)"}""")
        assertEquals("OPENAI_API_KEY was rejected (401)", warned.gev.credentialWarning)
        // No live agent answered: the probe didn't run, so nothing is known.
        assertEquals("OPENAI_API_KEY was rejected (401)", warned.on("session.info", """{"model":"m"}""").gev.credentialWarning)
        assertNull(warned.on("session.info", """{"model":"m","tools":{"web":["web_search"]}}""").gev.credentialWarning)
    }

    @Test
    fun aUsageLimitWithAResetTimeKeepsThePromptToAskAgain() {
        val asked = ChatState(messages = listOf(ChatMessage.User("u1", "Plan my week", sentText = "Plan my week"))).on("message.start")
        val failed = asked.on(
            "message.complete",
            """{"status":"error","error":"limit","error_surface":{"layer":"provider","code":"rate_limit","retryable":true,"resets_at":1800.5}}""",
        )
        val hit = assertNotNull(failed.gev.limitHit)
        assertEquals(1_800_500L, hit.resetsAtMillis)
        assertEquals("Plan my week", hit.promptText)
        assertEquals("u1", hit.promptKey)
        val usage = asked.on(
            "message.complete",
            """{"status":"error","error_surface":{"layer":"provider","code":"usage_limit","retryable":false,"usage_limit":{"gauge_id":"g","scope":"s","limit_name":"weekly","resets_at_ms":5000,"message":"Weekly limit reached"}}}""",
        )
        assertEquals(5000L, usage.gev.limitHit?.resetsAtMillis)
        assertEquals("Weekly limit reached", usage.gev.limitHit?.message)
        // An error without a reset time, or a turn that went fine, offers nothing.
        assertNull(asked.on("message.complete", """{"status":"error","error_surface":{"layer":"provider","code":"auth","retryable":false}}""").gev.limitHit)
        // The next turn is something else.
        assertNull(failed.on("message.start").gev.limitHit)
    }

    @Test
    fun askingAgainFitsOnlyWhileNothingNewWasAsked() {
        val hit = GevLimitHit(5_000, "u1", "Plan my week", armed = true)
        val state = ChatState(messages = listOf(ChatMessage.User("u1", "Plan my week")), gev = GevState(limitHit = hit))
        assertTrue(state.gevAskAgainFits(hit))
        assertEquals(65_000L, hit.askAgainAtMillis())
        assertFalse(state.copy(messages = state.messages + ChatMessage.User("u2", "Something else")).gevAskAgainFits(hit))
        assertFalse(state.copy(running = true).gevAskAgainFits(hit))
        assertFalse(state.copy(gev = GevState(limitHit = hit.copy(armed = false))).gevAskAgainFits(hit))
        assertFalse(state.copy(gev = GevState(limitHit = hit.copy(cancelled = true))).gevAskAgainFits(hit))
        assertFalse(state.copy(gev = GevState(limitHit = hit.copy(promptText = null))).gevAskAgainFits(hit))
    }

    @Test
    fun aResumeReportsLostTurnsAHeldQueueAndAnOpenTerminalRead() {
        val result = obj(
            """{"session_id":"rt1","running":false,"queue_held":true,
               "pending":[{"admission_id":"a1","status":"unknown","execution_generation":4,"text":"Deploy"},
                          {"admission_id":"a2","status":"queued","execution_generation":null,"text":"Then test"}],
               "open_requests":[{"id":"srq-9","method":"terminal.read","params":{"session_id":"rt1","count":20}}],
               "info":{"credential_warning":"key expired"}}""",
        )
        val state = ChatState().gevWithSnapshot(result, sessionAuthority = true, reconnected = false, before = ChatState())
        assertEquals(listOf(GevLostTurn("a1", 4, "Deploy")), state.gev.lostTurns)
        assertTrue(state.gev.queueHeld)
        assertEquals(1, state.gev.heldCount)
        assertEquals(listOf(GevTerminalRead("srq-9", null, 20)), state.gev.terminalReads)
        assertEquals("key expired", state.gev.credentialWarning)
        assertTrue(state.gev.interrupted!!.restart)
        assertTrue(state.gevShowsInterrupted())
        // Off the authority there are no admissions to settle.
        assertTrue(ChatState().gevWithSnapshot(result, sessionAuthority = false, reconnected = false, before = ChatState()).gev.lostTurns.isEmpty())
    }

    @Test
    fun aTurnThatStoppedWhileAwayOffersToPickUpFromItsLastFinishedStep() {
        val tool = ToolActivity("t1", "read_file", detail = "notes.md", completed = true)
        val before = ChatState(
            running = true,
            messages = listOf(
                ChatMessage.User("u1", "Summarize notes"),
                ChatMessage.Assistant("a1", tools = listOf(tool, ToolActivity("t2", "terminal", running = true)), streaming = true),
            ),
        )
        val idle = obj("""{"session_id":"rt2","running":false}""")
        val after = before.copy(running = false, messages = before.messages.take(1))
            .gevWithSnapshot(idle, sessionAuthority = false, reconnected = true, before = before)
        assertEquals(tool, after.gev.interrupted?.lastStep)
        assertTrue(after.gevShowsInterrupted())
        // The transcript read later shows the reply finished after all: no card.
        val finished = after.copy(messages = after.messages + ChatMessage.Assistant("row-3", text = "Here is the summary."))
        assertFalse(finished.gevShowsInterrupted())
        // Not after a first open, nor while the turn still runs.
        assertNull(before.copy(running = false).gevWithSnapshot(idle, false, reconnected = false, before = before).gev.interrupted)
    }

    @Test
    fun aTerminalReadIsAnsweredInDesktopsShape() {
        val lines = (1..30).map { "line $it" } + listOf("", "")
        val value = obj(gevTerminalReadValue(lines, start = null, count = null, viewportRows = 5))
        assertEquals(32, value["total_lines"]!!.jsonPrimitive.int)
        assertEquals(27, value["start"]!!.jsonPrimitive.int)
        assertEquals("line 28\nline 29\nline 30", value["text"]!!.jsonPrimitive.content)
        val window = obj(gevTerminalReadValue(lines, start = 0, count = 2, viewportRows = 5))
        assertEquals("line 1\nline 2", window["text"]!!.jsonPrimitive.content)
        assertEquals("", gevTerminalReadValue(emptyList(), null, null))
        assertEquals("", gevTerminalReadPasted("   "))
        assertEquals("a\nb", obj(gevTerminalReadPasted("a\r\nb"))["text"]!!.jsonPrimitive.content)
        assertEquals("{\"value\":\"\"}", gevTerminalReadAnswer("").toString())
        val asked = ChatState().gevWithTerminalRead("srq-1", obj("""{"session_id":"rt1","start":3}"""), 42)
        assertEquals(GevTerminalRead("srq-1", 3, null, 42), asked.gev.terminalReads.single())
        assertEquals(asked, asked.gevWithTerminalRead("srq-1", null, 50))
        assertTrue(asked.on("request.cancel", """{"id":"srq-1"}""").gev.terminalReads.isEmpty())
    }

    @Test
    fun aReclaimIsOursOnlyForTheAttachedRuntime() {
        val event = GatewayEvent(GEV_SESSION_RECLAIMED, obj("""{"session_id":"rt1","stored_session_id":"s1","reason":"idle_timeout"}"""), "", null)
        assertTrue(gevReclaimedHere(event, "rt1"))
        assertFalse(gevReclaimedHere(event, "rt2"))
        assertFalse(gevReclaimedHere(event, null))
        assertEquals("idle_timeout", gevReclaimReason(event))
    }

    @Test
    fun hostPressurePicksTheWorstAndAnUnknownReadingKeepsTheLast() {
        val critical = GevHostPressure.reconcile(
            GevHostPressure(),
            obj("""{"memory":{"pressure":"elevated","last_boot_suspected_oom":true,"boot_id":"b1"},"disk":{"pressure":"critical","free_mb":120}}"""),
        )
        assertEquals(GevPressureTrigger.DiskCritical, critical.trigger)
        assertEquals(120.0, critical.diskFreeMb)
        val stale = GevHostPressure.reconcile(critical, obj("""{"memory":{"pressure":"unknown","boot_id":"b1"},"disk":{"pressure":"unknown"}}"""))
        assertEquals(GevPressure.Critical, stale.disk)
        assertEquals(GevPressure.Elevated, stale.memory)
        val diskFine = GevHostPressure.reconcile(stale, obj("""{"memory":{"pressure":"ok","last_boot_suspected_oom":true,"boot_id":"b2"},"disk":{"pressure":"ok"}}"""))
        assertEquals(GevPressureTrigger.OomRestart, diskFine.trigger)
        assertEquals("OomRestart:b2", diskFine.dismissKey)
        assertNull(GevHostPressure.reconcile(diskFine, obj("""{"memory":{"pressure":"ok"},"disk":{"pressure":"ok"}}""")).trigger)
        // An older Hermes without the blocks changes nothing.
        assertEquals(critical, GevHostPressure.reconcile(critical, obj("""{"version":"0.20"}""")))
        assertEquals(
            GevPressureTrigger.MemoryCritical,
            GevHostPressure.reconcile(GevHostPressure(), obj("""{"memory":{"pressure":"critical"},"disk":{"pressure":"elevated"}}""")).trigger,
        )
    }

    @Test
    fun seriesKeepTheLastReadingsAndIssuesGoWorstFirst() {
        var series = GevSeries(capacity = 3)
        for (v in listOf(1.0, 2.0, null, 3.0, 4.0)) series = series.plus(v)
        assertEquals(listOf(2.0, 3.0, 4.0), series.values)
        val issues = listOf(GevConfigIssue("warning", "w"), GevConfigIssue("error", "e"))
        assertEquals(listOf("e", "w"), issues.gevWorstFirst().map { it.message })
    }

    @Test
    fun delegationStatusParsesTheLimitsAndActiveSubagents() {
        val status = GevDelegationStatus.parse(obj(
            """{"active":[{"subagent_id":"sa1","goal":"Read docs","model":"m","depth":1,"tool_count":3}],"paused":true,"max_spawn_depth":2,"max_concurrent_children":4}""",
        ))!!
        assertTrue(status.paused)
        assertEquals(2, status.maxSpawnDepth)
        assertEquals(4, status.maxConcurrentChildren)
        assertEquals("Read docs", status.active.single().goal)
        assertNull(GevDelegationStatus.parse(obj("""{"error":"x"}""")))
    }
}

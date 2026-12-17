package dev.hermeskotlin.core.notify3

import dev.hermeskotlin.core.chat.ApprovalChoice
import dev.hermeskotlin.core.chat.ChatMessage
import dev.hermeskotlin.core.chat.ChatState
import dev.hermeskotlin.core.chat.InputRequest
import dev.hermeskotlin.core.chat.ToolActivity
import dev.hermeskotlin.core.chat.TurnOutcome
import dev.hermeskotlin.core.inbox.InboxStore
import dev.hermeskotlin.core.storage.InMemoryKeyValueStore
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class Notify3EventsTest {

    // --- Desktop messages ---

    @Test
    fun aReplyToThisPhonesPromptAlwaysNotifies() {
        for (setting in Notify3DesktopReplies.entries) {
            assertTrue(Notify3DesktopAway.notifies(setting, startedHere = true, lastInputMillis = 0, nowMillis = 1))
        }
    }

    @Test
    fun aReplyToAComputersPromptFollowsTheSetting() {
        val now = 10_000_000L
        val fresh = now - 60_000L
        val old = now - Notify3DesktopAway.ACTIVE_MS
        assertTrue(Notify3DesktopAway.notifies(Notify3DesktopReplies.Always, false, fresh, now))
        assertFalse(Notify3DesktopAway.notifies(Notify3DesktopReplies.Never, false, old, now))
        assertFalse(Notify3DesktopAway.notifies(Notify3DesktopReplies.WhenAway, false, fresh, now))
        assertTrue(Notify3DesktopAway.notifies(Notify3DesktopReplies.WhenAway, false, old, now))
        assertTrue(Notify3DesktopAway.notifies(Notify3DesktopReplies.WhenAway, false, null, now))
        // A patched gateway's word wins over the guess.
        assertTrue(Notify3DesktopAway.notifies(Notify3DesktopReplies.WhenAway, false, fresh, now, presence = false))
        assertFalse(Notify3DesktopAway.notifies(Notify3DesktopReplies.WhenAway, false, old, now, presence = true))
    }

    @Test
    fun presenceReadsEitherShape() {
        assertEquals(true, Notify3DesktopAway.readPresence(buildJsonObject { put("active", true) }))
        assertEquals(false, Notify3DesktopAway.readPresence(buildJsonObject { put("clients", buildJsonArray { add(buildJsonObject { put("idle_seconds", 900) }) }) }))
        assertEquals(true, Notify3DesktopAway.readPresence(buildJsonObject { put("clients", buildJsonArray { add(buildJsonObject { put("idle_seconds", 12.5) }) }) }))
        assertNull(Notify3DesktopAway.readPresence(buildJsonObject { put("other", 1) }))
        assertNull(Notify3DesktopAway.readPresence(null))
    }

    @Test
    fun aTurnIsThisPhonesWhenSeenStartingHereOrJustSentFromANotification() {
        Notify3LocalTurns.started("n3-a", 1_000, here = true)
        assertTrue(Notify3LocalTurns.startedHere("n3-a"))
        Notify3LocalTurns.started("n3-b", 1_000, here = false)
        assertFalse(Notify3LocalTurns.startedHere("n3-b"))
        assertEquals(1_000L, Notify3LocalTurns.startedAtMillis("n3-b"))
        Notify3LocalTurns.sent("n3-c", 5_000)
        Notify3LocalTurns.started("n3-c", 6_000, here = false)
        assertTrue(Notify3LocalTurns.startedHere("n3-c"))
        // A start never seen notifies, as before.
        assertTrue(Notify3LocalTurns.startedHere("n3-unknown"))
    }

    // --- Turn cues ---

    private fun state(running: Boolean, tools: List<ToolActivity> = emptyList(), outcome: TurnOutcome? = null, requests: List<InputRequest> = emptyList(), id: String = "s1") =
        ChatState(
            storedSessionId = id,
            running = running,
            messages = listOf(ChatMessage.Assistant("a1", tools = tools, streaming = running, outcome = outcome)),
            inputRequests = requests,
        )

    @Test
    fun cuesFollowTheTurn() {
        val idle = state(running = false, outcome = TurnOutcome.Complete)
        val started = state(running = true)
        assertEquals(listOf(Notify3Cue.Started), notify3Cues(idle, started))
        val tool = state(running = true, tools = listOf(ToolActivity("t1", "terminal", running = true)))
        assertEquals(listOf(Notify3Cue.ToolStarted), notify3Cues(started, tool))
        val done = state(running = true, tools = listOf(ToolActivity("t1", "terminal", running = false)))
        assertEquals(listOf(Notify3Cue.ToolDone), notify3Cues(tool, done))
        val failed = state(running = true, tools = listOf(ToolActivity("t1", "terminal", running = false, failed = true)))
        assertEquals(listOf(Notify3Cue.ToolFailed), notify3Cues(tool, failed))
        val approval = InputRequest.Approval("r1", "rm -rf build", "", "terminal", listOf(ApprovalChoice.Once, ApprovalChoice.Deny))
        assertEquals(listOf(Notify3Cue.NeedsYou), notify3Cues(done, state(running = true, tools = done.messages.filterIsInstance<ChatMessage.Assistant>().first().tools, requests = listOf(approval))))
        assertEquals(listOf(Notify3Cue.Finished), notify3Cues(done, state(running = false, tools = done.messages.filterIsInstance<ChatMessage.Assistant>().first().tools, outcome = TurnOutcome.Complete)))
        assertEquals(listOf(Notify3Cue.Failed), notify3Cues(started, state(running = false, outcome = TurnOutcome.Error)))
        // Stopped by the user: nothing to tell.
        assertEquals(emptyList(), notify3Cues(started, state(running = false, outcome = TurnOutcome.Interrupted)))
    }

    @Test
    fun noCuesForAnotherChatOrAHistoryLoading() {
        assertEquals(emptyList(), notify3Cues(state(running = true), state(running = false, id = "s2")))
        assertEquals(emptyList(), notify3Cues(null, state(running = true)))
        // A chat's history comes in with finished tools: no turn ran.
        val loaded = state(running = false, tools = listOf(ToolActivity("t1", "terminal", running = false)), outcome = TurnOutcome.Complete)
        assertEquals(emptyList(), notify3Cues(ChatState(storedSessionId = "s1"), loaded))
    }

    @Test
    fun theLimiterKeepsOneTonePerChatEveryTwoSecondsAndCalmBuzzes() {
        val limiter = Notify3CueLimiter()
        assertTrue(limiter.tone("a", 1_000))
        assertFalse(limiter.tone("a", 2_500))
        assertTrue(limiter.tone("b", 2_500))
        assertTrue(limiter.tone("a", 3_000))
        assertTrue(limiter.buzz(Notify3Cue.ToolStarted, 10_000))
        assertFalse(limiter.buzz(Notify3Cue.ToolStarted, 10_300))
        // What matters gets through anyway.
        assertTrue(limiter.buzz(Notify3Cue.Finished, 10_400))
    }

    @Test
    fun tonesAreShortQuietPcm() {
        for (tone in Notify3Tone.entries) {
            val samples = notify3ToneSamples(tone, 44_100)
            assertTrue(samples.size in 4_000..20_000, "${tone.name}: ${samples.size}")
            assertTrue(samples.any { it != 0.toShort() })
            assertTrue(samples.all { kotlin.math.abs(it.toInt()) <= (Short.MAX_VALUE * 0.36).toInt() })
        }
        assertTrue(notify3BuzzPattern(Notify3Cue.Failed).size > notify3BuzzPattern(Notify3Cue.ToolStarted).size)
    }

    // --- Shell hooks ---

    @Test
    fun hookEventsAreReadFromTheirIdsOnly() {
        val done = assertNotNull(Notify3HookEvent.parse("""{"hook_event_name":"on_session_end","profile":"writer","session_id":"20261217_abc","extra":{"platform":"tui","completed":true}}"""))
        assertEquals(Notify3HookEvent.Kind.Done, done.kind)
        assertEquals("writer", done.profile)
        assertTrue(done.tellable)
        // A dropped connection's second event, a Telegram chat's turn and a cron run aren't the app's to tell.
        assertFalse(Notify3HookEvent.parse("""{"hook_event_name":"on_session_end","session_id":"s","extra":{"platform":"tui","completed":false,"interrupted":true}}""")!!.tellable)
        assertFalse(Notify3HookEvent.parse("""{"hook_event_name":"on_session_end","session_id":"s","extra":{"platform":"telegram","completed":true}}""")!!.tellable)
        val approval = assertNotNull(Notify3HookEvent.parse("""{"hook_event_name":"on_human_input_request","session_id":"s","extra":{"kind":"approval","request_id":"r1","platform":"cli"}}"""))
        assertEquals(Notify3HookEvent.Kind.Approval, approval.kind)
        assertTrue(approval.tellable)
        assertEquals("default", approval.profile)
        val card = assertNotNull(Notify3HookEvent.parse("""{"hook_event_name":"kanban_task_blocked","profile":"ops","extra":{"task_id":"t_9","board":"main"}}"""))
        assertEquals(Notify3HookEvent.Kind.TaskBlocked, card.kind)
        assertEquals("t_9", card.taskId)
        assertEquals("main", card.board)
        assertTrue(card.tellable)
    }

    @Test
    fun anythingElseOnTheTopicIsDropped() {
        assertNull(Notify3HookEvent.parse("Daily report: all good"))
        assertNull(Notify3HookEvent.parse("""{"hook_event_name":"post_tool_call","session_id":"s"}"""))
        assertNull(Notify3HookEvent.parse("""{"hook_event_name":"on_session_end","session_id":"../../etc"}"""))
        assertNull(Notify3HookEvent.parse("""{"hook_event_name":"on_human_input_request","session_id":"s","extra":{"kind":"secret"}}"""))
        assertNull(Notify3HookEvent.parse("{" + "x".repeat(5_000)))
        assertNull(Notify3HookEvent.parse("""{"hook_event_name":"kanban_task_completed","profile":"p"}"""))
    }

    @Test
    fun aNewTopicHasTheShapeTheNtfyClientTakesAndARepeatIsDropped() {
        val topic = Notify3HookEvent.newTopic(Random(7))
        assertTrue(Regex("^hp-[0-9a-f]{32}$").matches(topic), topic)
        val recent = Notify3RecentKeys(windowMs = 1_000)
        assertTrue(recent.firstTime("k", 0))
        assertFalse(recent.firstTime("k", 500))
        assertTrue(recent.firstTime("k", 2_000))
    }

    // --- Kanban ---

    @Test
    fun theFirstLookOnlyRecordsAndChangesAreTold() {
        val asks = Notify3Card("t1", "Pick a DB", "blocked", assignee = "ops", blockKind = "needs_input", latestSummary = "Postgres or SQLite?")
        val stops = Notify3Card("t2", "Deploy", "blocked", assignee = "ops", blockKind = "transient", lastFailureError = "timeout")
        val done = Notify3Card("t3", "Write docs", "done", assignee = "writer")
        val mine = Notify3Card("t4", "Buy milk", "done")
        val cards = listOf(asks, stops, done, mine)
        assertEquals(emptyList(), notify3KanbanAlerts(null, cards))
        val before = notify3KanbanMarks(cards.map { it.copy(status = "running", blockKind = null) })
        val alerts = notify3KanbanAlerts(before, cards).map { it.first.id to it.second }
        assertEquals(listOf("t1" to Notify3CardAlert.Asks, "t2" to Notify3CardAlert.Stopped, "t3" to Notify3CardAlert.Finished), alerts)
        // Nothing new: nothing told. The same card blocked on a new question is told again.
        assertEquals(emptyList(), notify3KanbanAlerts(notify3KanbanMarks(cards), cards))
        val again = asks.copy(latestSummary = "And which region?")
        assertEquals(listOf(Notify3CardAlert.Asks), notify3KanbanAlerts(notify3KanbanMarks(cards), listOf(again)).map { it.second })
        // A card the user marked done here isn't told as a bot finishing it.
        assertEquals(emptyList(), notify3KanbanAlerts(before, listOf(done), mine = setOf("t3")))
    }

    // --- The gateway's own Inbox ---

    @Test
    fun inboxItemsAreReadLooselyAndNamedLikeHeraldPushRuns() {
        val page = Notify3GatewayInbox.parse(
            buildJsonObject {
                put("items", buildJsonArray {
                    add(buildJsonObject {
                        put("session_id", "cron_abc_20261217")
                        put("job_id", "abc")
                        put("job_name", "Morning brief")
                        put("delivered_at", 1_797_500_000.25)
                        put("preview", "3 meetings today")
                        put("unread", true)
                        put("running", false)
                    })
                    add(buildJsonObject { put("job_id", "no-session") })
                })
                put("unread_count", 4)
            },
        )
        assertEquals(1, page.items.size)
        assertEquals(4, page.unreadCount)
        val run = page.items.single().asRun()
        assertEquals("default/abc/2026-12-17_09-33-20", run.key)
        assertEquals("Morning brief", run.title)
        assertEquals("cron_abc_20261217", run.session)
        assertEquals(1_797_500_000L, run.at)
        assertEquals("1970-01-01_00-00-00", notify3RunName(0))
        assertEquals("2000-02-29_23-59-59", notify3RunName(951_868_799))
    }

    @Test
    fun theGatewaysReadStateReplacesThePhonesForItsRuns() = runTest {
        val store = InboxStore(InMemoryKeyValueStore())
        val url = "https://gateway.test"
        store.bind(url, now = 2_000_000_000)
        val runs = listOf(
            Notify3InboxItem("s1", "j", "J", 1_900_000_000.0, "a", unread = true, running = false).asRun(),
            Notify3InboxItem("s2", "j", "J", 1_900_000_100.0, "b", unread = false, running = false).asRun(),
        )
        store.replace(url, runs, complete = true)
        // Before: older than the Inbox's start here, so both count as read.
        assertEquals(0, store.state.value.unread)
        store.notify3TakeReadState(url, runs, setOf(runs[0].key))
        assertTrue(store.state.value.isUnread(runs[0]))
        assertFalse(store.state.value.isUnread(runs[1]))
        assertEquals(1, store.state.value.unread)
    }

    @Test
    fun anOlderGatewayIsToldApartFromOtherFailures() {
        assertTrue(Notify3GatewayInbox.unsupported(dev.hermeskotlin.core.rpc.RpcException(-32601, "Method not found")))
        assertTrue(Notify3GatewayInbox.unsupported(dev.hermeskotlin.core.rpc.RpcException(4000, "unknown method: inbox.list")))
        assertFalse(Notify3GatewayInbox.unsupported(dev.hermeskotlin.core.rpc.RpcException(4003, "permission_denied", reason = "permission_denied")))
    }

    @Suppress("unused")
    private val keep = JsonPrimitive(0)
}

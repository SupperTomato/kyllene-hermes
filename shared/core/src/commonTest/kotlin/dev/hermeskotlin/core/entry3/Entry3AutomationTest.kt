package dev.hermeskotlin.core.entry3

import dev.hermeskotlin.core.bots.Bot
import dev.hermeskotlin.core.bots.BotSession
import dev.hermeskotlin.core.chat.ChatMessage
import dev.hermeskotlin.core.chat.ChatState
import dev.hermeskotlin.core.sessions.SessionSummary
import dev.hermeskotlin.core.settings.AppSettings
import dev.hermeskotlin.core.settings.EntryAutomation3Settings
import dev.hermeskotlin.core.settings.ThemeMode
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class Entry3AutomationTest {

    private val finished = Entry3TaskerHappened(Entry3TaskerEvent.ReplyFinished, "chat-1", "Trip", "Here is the plan", 5_000L)

    @Test
    fun aTaskerProfileFiresOnItsOwnEventAndChat() {
        assertTrue(entry3TaskerMatches(Entry3TaskerEvent.ReplyFinished, "", finished))
        assertTrue(entry3TaskerMatches(Entry3TaskerEvent.Any, "", finished))
        assertFalse(entry3TaskerMatches(Entry3TaskerEvent.ReplyFailed, "", finished))
        assertTrue(entry3TaskerMatches(Entry3TaskerEvent.ReplyFinished, "trip", finished))
        assertFalse(entry3TaskerMatches(Entry3TaskerEvent.ReplyFinished, "other", finished))
        // An unfilled Tasker variable filters nothing.
        assertTrue(entry3TaskerMatches(Entry3TaskerEvent.ReplyFinished, "%chat", finished))
        val failedJob = finished.copy(event = Entry3TaskerEvent.JobFailed)
        assertTrue(entry3TaskerMatches(Entry3TaskerEvent.JobReport, "", failedJob))
        assertFalse(entry3TaskerMatches(Entry3TaskerEvent.JobFailed, "", finished.copy(event = Entry3TaskerEvent.JobReport)))
    }

    @Test
    fun taskerGetsTheTextOnlyWhenAllowed() {
        assertEquals("", entry3TaskerVariables(finished, withText = false)["%hermes_text"])
        assertEquals("Here is the plan", entry3TaskerVariables(finished, withText = true)["%hermes_text"])
        val vars = entry3TaskerVariables(finished, withText = false)
        assertEquals("reply_finished", vars["%hermes_event"])
        assertEquals("chat-1", vars["%hermes_chat_id"])
        assertEquals("5", vars["%hermes_time"])
    }

    private fun sharing(vararg keys: String) = AppSettings(entryAutomation3 = EntryAutomation3Settings(agentSettings = true, agentSettingsKeys = keys.toList()))

    @Test
    fun nothingIsSharedWithHermesUntilTurnedOnAndTicked() {
        assertTrue(Entry3AgentSettings.shared(AppSettings()).isEmpty())
        assertTrue(Entry3AgentSettings.shared(AppSettings(entryAutomation3 = EntryAutomation3Settings(agentSettingsKeys = listOf("chat.wrap_code")))).isEmpty())
        assertEquals(listOf("chat.wrap_code"), Entry3AgentSettings.shared(sharing("chat.wrap_code", "made.up")).map { it.key })
    }

    @Test
    fun aChangeIsRefusedOutsideTheTickedSettingsOrWithAValueTheyDontTake() {
        val s = sharing("chat.wrap_code", "appearance.theme", "voice.call_silence_seconds")
        assertNull(Entry3AgentSettings.refusal(s, "chat.wrap_code", "on"))
        assertNotNull(Entry3AgentSettings.refusal(s, "chat.show_timestamps", "on"))
        assertNotNull(Entry3AgentSettings.refusal(s, "app_lock", "off"))
        assertNotNull(Entry3AgentSettings.refusal(s, "appearance.theme", "purple"))
        assertNotNull(Entry3AgentSettings.refusal(s, "voice.call_silence_seconds", "600"))
        assertNull(Entry3AgentSettings.refusal(s, "voice.call_silence_seconds", "30"))
    }

    @Test
    fun noSharedSettingCanReachSecurityOrPrivacySettings() {
        // Every setting on the list flipped to each of its values leaves the guarded ones as they were.
        val start = AppSettings(appLock = true, phoneTools = true, phoneToolsOn = listOf("phone_sound"), notifyHideContent = true, phoneDataGuard = true)
        for (setting in Entry3AgentSettings.ALL) {
            val values = when (setting.kind) {
                Entry3SharedSetting.Kind.Switch -> listOf("on", "off")
                Entry3SharedSetting.Kind.Choice -> setting.choices
                Entry3SharedSetting.Kind.Number -> listOf("0", "60")
            }
            for (v in values) {
                val changed = setting.set(start, v)
                assertNotNull(changed, "${setting.key}=$v")
                assertEquals(start.appLock, changed.appLock)
                assertEquals(start.phoneTools, changed.phoneTools)
                assertEquals(start.phoneToolsOn, changed.phoneToolsOn)
                assertEquals(start.phoneToolsAsk, changed.phoneToolsAsk)
                assertEquals(start.notifyHideContent, changed.notifyHideContent)
                assertEquals(start.phoneDataGuard, changed.phoneDataGuard)
                assertEquals(start.approvals3, changed.approvals3)
                assertEquals(start.approvals3Phone, changed.approvals3Phone)
                assertEquals(start.phoneTools3, changed.phoneTools3)
                assertEquals(start.entryAutomation3, changed.entryAutomation3)
                assertEquals(start.wakePhrase, changed.wakePhrase)
                assertEquals(v, setting.value(changed))
            }
        }
        Entry3AgentSettings.ALL.forEach { s ->
            listOf("lock", "approval", "phone_tool", "privacy", "notif", "secure", "agent").forEach { word -> assertFalse(word in s.key, s.key) }
        }
    }

    @Test
    fun theToolListsTheSharedSettingsAndReadsItsArguments() {
        val s = sharing("appearance.theme").copy(theme = ThemeMode.Dark)
        val list = Entry3AgentSettings.listJson(s)["settings"] as JsonArray
        assertEquals(1, list.size)
        assertEquals("dark", (list[0] as JsonObject)["value"]?.jsonPrimitive?.content)
        assertEquals(Entry3AgentSettings.Request.List, Entry3AgentSettings.parse(JsonObject(emptyMap())))
        assertEquals(
            Entry3AgentSettings.Request.Change("appearance.theme", "light"),
            Entry3AgentSettings.parse(buildJsonObject { put("action", "set"); put("key", "appearance.theme"); put("value", "light") }),
        )
        assertNull(Entry3AgentSettings.parse(buildJsonObject { put("action", "delete") }))
        assertEquals(ThemeMode.Light, Entry3AgentSettings.byKey("appearance.theme")!!.set(s, "LIGHT")!!.theme)
        assertEquals("applied", Entry3AgentSettings.resultJson(Entry3AgentSettings.Outcome.Applied, "k", "on", "off")["status"]?.jsonPrimitive?.content)
        assertEquals(JsonPrimitive("on"), Entry3AgentSettings.resultJson(Entry3AgentSettings.Outcome.Applied, "k", "on", "off")["value"])
    }

    private fun chat(id: String, pinned: Boolean = false, active: Double = 0.0, archived: Boolean = false, title: String? = id) =
        SessionSummary(id = id, title = title, pinned = pinned, lastActive = active, archived = archived)

    @Test
    fun chatShortcutsArePinnedThenRecentAndNoneUnderAppLock() {
        val chats = listOf(chat("a", active = 5.0), chat("b", pinned = true, active = 1.0), chat("c", active = 9.0), chat("d", archived = true, active = 20.0))
        val picked = Entry3ChatShortcuts.pick(chats, "https://gw", null, max = 3, on = true, locked = false)
        assertEquals(listOf("b", "c", "a"), picked.map { it.sessionId })
        assertTrue(Entry3ChatShortcuts.pick(chats, "https://gw", null, max = 3, on = true, locked = true).isEmpty())
        assertTrue(Entry3ChatShortcuts.pick(chats, "https://gw", null, max = 3, on = false, locked = false).isEmpty())
        assertEquals(2, Entry3ChatShortcuts.pick(chats, "https://gw", null, max = 2, on = true, locked = false).size)
    }

    @Test
    fun aChatShortcutFromAnotherGatewayOrProfileIsToldApart() {
        val id = Entry3ChatShortcuts.pick(listOf(chat("s1")), "https://gw", "work", 1, true, false).single().id
        val (scope, chat) = Entry3ChatShortcuts.parse(id)!!
        assertEquals("s1", chat)
        assertTrue(Entry3ChatShortcuts.sameScope(scope, "https://gw", "work"))
        assertFalse(Entry3ChatShortcuts.sameScope(scope, "https://gw", null))
        assertFalse(Entry3ChatShortcuts.sameScope(scope, "https://other", "work"))
        assertFalse("gw" in id)
        assertNull(Entry3ChatShortcuts.parse("bot:default"))
    }

    @Test
    fun theBotWallPutsWhoNeedsYouFirst() {
        val now = 1_000.0
        val bots = listOf(
            Bot("idle"),
            Bot("busy", workerSession = BotSession(id = "w1", lastActive = now - 30)),
            Bot("asking", canonicalSession = BotSession(id = "c9")),
            Bot("stale", workerSession = BotSession(id = "w2", lastActive = now - 600)),
        )
        val rows = entry3BotRows(bots, waitingChats = setOf("c9"), nowSeconds = now)
        assertEquals(listOf("asking", "busy", "idle", "stale"), rows.map { it.name })
        assertEquals(listOf(Entry3BotRow.State.NeedsYou, Entry3BotRow.State.Working, Entry3BotRow.State.Idle, Entry3BotRow.State.Idle), rows.map { it.state })
        assertEquals(2, entry3BotRows(bots, emptySet(), now, max = 2).size)
    }

    @Test
    fun theMiniChatKeepsTheNewestWithinItsBounds() {
        val state = ChatState(
            title = "Trip",
            running = true,
            messages = listOf(
                ChatMessage.User("u1", "first question"),
                ChatMessage.Assistant("a1", "first answer"),
                ChatMessage.User("u2", "second question"),
                ChatMessage.Assistant("a2", "x".repeat(100), streaming = true),
            ),
        )
        val mini = entry3MiniChat(state, maxLines = 2, maxChars = 60)
        assertEquals("Trip", mini.title)
        assertTrue(mini.hasMore)
        assertEquals(listOf("u2", "a2"), mini.lines.map { it.key })
        assertTrue(mini.lines.last().text.startsWith("…"))
        assertTrue(mini.lines.last().streaming)
        assertTrue(mini.lines.sumOf { it.text.length } <= 60)
        val all = entry3MiniChat(state)
        assertFalse(all.hasMore)
        assertEquals(4, all.lines.size)
    }
}

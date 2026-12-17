package dev.hermeskotlin.core.voice

import dev.hermeskotlin.core.sessions.SessionMessage
import dev.hermeskotlin.core.sessions.SessionSummary
import dev.hermeskotlin.core.storage.InMemoryKeyValueStore
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonPrimitive
import kotlin.test.Test
import kotlin.test.assertEquals

class RecentAudioTest {
    private fun row(id: Long, role: String, text: String, at: Double) = SessionMessage(id = id, role = role, content = JsonPrimitive(text), timestamp = at)

    @Test
    fun hermesAudioRepliesComeNewestFirstAcrossChats() {
        val sessions = listOf(SessionSummary(id = "a", title = "Walk", lastActive = 200.0), SessionSummary(id = "b", title = "", lastActive = 300.0))
        val rows = mapOf(
            "a" to listOf(
                row(1, "user", "MEDIA: /tmp/my-note.ogg", 100.0),
                row(2, "assistant", "Here it is.\nMEDIA: /tmp/answer.mp3", 110.0),
                row(3, "assistant", "A picture.\nMEDIA: /tmp/cat.png", 120.0),
            ),
            "b" to listOf(row(4, "assistant", "MEDIA: /tmp/later.ogg", 250.0)),
        )
        val items = recentAudioItems(sessions, { rows[it] })
        assertEquals(listOf("later.ogg", "answer.mp3"), items.map { it.name })
        assertEquals(listOf("b", "a"), items.map { it.sessionId })
        // An empty title is none.
        assertEquals(listOf(null, "Walk"), items.map { it.chatTitle })
    }

    @Test
    fun onlyTheMostRecentChatsAndAtMostTheCapAreKept() {
        val sessions = (1..5).map { SessionSummary(id = "s$it", lastActive = it.toDouble()) }
        val items = recentAudioItems(sessions, { id -> (1..4).map { n -> row(n.toLong(), "assistant", "MEDIA: /tmp/$id-$n.mp3", n + id.drop(1).toDouble() * 10) } }, maxSessions = 2, maxItems = 5)
        assertEquals(5, items.size)
        assertEquals(setOf("s5", "s4"), items.map { it.sessionId }.toSet())
        assertEquals("s5-4.mp3", items.first().name)
    }

    @Test
    fun aPlayedClipIsntNewAgainAfterARestart() = runTest {
        val store = InMemoryKeyValueStore()
        RecentAudioHeard(store).played("k1")
        val again = RecentAudioHeard(store)
        assertEquals(listOf("k1"), again.refresh())
    }
}

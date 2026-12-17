package dev.hermeskotlin.core.cache

import dev.hermeskotlin.core.gateway.GatewayUrl
import dev.hermeskotlin.core.sessions.SessionListFilter
import dev.hermeskotlin.core.sessions.SessionMessage
import dev.hermeskotlin.core.sessions.SessionSummary
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonPrimitive
import kotlin.coroutines.EmptyCoroutineContext
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull

class OfflineCacheTest {

    private val home = GatewayUrl.parse("https://hermes.example.ts.net")
    private val work = GatewayUrl.parse("https://work.example.ts.net")
    private var clock = 1_000L
    private val dao = InMemoryOfflineDao()
    private val cache = OfflineCache(dao, PlainSealer, EmptyCoroutineContext) { clock }

    private fun message(id: Long, role: String, text: String = "m$id") = SessionMessage(id = id, role = role, content = JsonPrimitive(text))

    @Test
    fun aListComesBackInOrderForItsGatewayProfileAndFilterOnly() = runTest {
        val rows = listOf(SessionSummary("b", title = "Beta", pinned = true), SessionSummary("a", title = "Alpha"))
        cache.saveList(home, null, SessionListFilter.Recent, rows)

        val saved = assertNotNull(cache.savedList(home, null, SessionListFilter.Recent))
        assertEquals(rows, saved.sessions)
        assertEquals(1_000L, saved.savedAt)
        assertNull(cache.savedList(home, null, SessionListFilter.Archived))
        assertNull(cache.savedList(home, "coder", SessionListFilter.Recent))
        assertNull(cache.savedList(work, null, SessionListFilter.Recent))
    }

    @Test
    fun aNewerListLeadsAndTheChatsItNoLongerListsStay() = runTest {
        cache.saveList(home, null, SessionListFilter.Recent, listOf(SessionSummary("a"), SessionSummary("b")))
        clock = 2_000L
        cache.saveList(home, null, SessionListFilter.Recent, listOf(SessionSummary("c"), SessionSummary("a")))

        val saved = assertNotNull(cache.savedList(home, null, SessionListFilter.Recent))
        assertEquals(listOf("c", "a", "b"), saved.sessions.map { it.id })
        assertEquals(2_000L, saved.savedAt)
    }

    @Test
    fun everyRowOfALongChatIsKept() = runTest {
        val rows = (1L..503L).map { message(it, if (it % 2 == 1L) "user" else "assistant") }
        cache.saveTranscript(home, null, "s1", rows, rowsSessionId = "s1")

        val saved = assertNotNull(cache.savedTranscript(home, null, "s1"))
        assertEquals(rows, saved.rows)
        assertEquals("s1", saved.rowsSessionId)
    }

    @Test
    fun aNewerReadIsAddedToTheSavedCopyAndATurnUndoneThereGoes() = runTest {
        // Read back to row 1 while scrolling; then only the newest page is read again.
        cache.saveTranscript(home, null, "s1", (1L..6L).map { message(it, if (it % 2 == 1L) "user" else "assistant") }, "s1")
        cache.saveTranscript(home, null, "s1", listOf(message(5, "user", "edited"), message(7, "assistant")), "s1")

        val saved = assertNotNull(cache.savedTranscript(home, null, "s1"))
        // 1-4 stay from before, 5 is the newer copy, 6 was undone on the gateway, 7 is new.
        assertEquals(listOf(1L, 2L, 3L, 4L, 5L, 7L), saved.rows.map { it.id })
        assertEquals("edited", saved.rows[4].text)
    }

    @Test
    fun aRowTooBigToReadBackIsKeptWithoutItsText() = runTest {
        val huge = "x".repeat(OfflineCache.MAX_ROW_BYTES + 1)
        val rows = listOf(message(1, "user"), message(2, "tool", huge), message(3, "assistant"))
        cache.saveTranscript(home, null, "s1", rows, rowsSessionId = "s1")

        val saved = assertNotNull(cache.savedTranscript(home, null, "s1"))
        assertEquals(listOf(1L, 2L, 3L), saved.rows.map { it.id })
        assertEquals(OfflineCache.TOO_BIG_NOTE, saved.rows[1].text)
    }

    @Test
    fun oversizedReasoningProjectionsAreOmittedWithoutDroppingTheTurn() = runTest {
        val huge = "x".repeat(OfflineCache.MAX_ROW_BYTES + 1)
        val row = message(2, "assistant").copy(displayReasoning = huge, displayCommentary = listOf(huge))
        cache.saveTranscript(home, null, "s1", listOf(message(1, "user"), row), rowsSessionId = "s1")
        val saved = assertNotNull(cache.savedTranscript(home, null, "s1"))
        assertEquals(listOf(1L, 2L), saved.rows.map { it.id })
        assertEquals(OfflineCache.TOO_BIG_NOTE, saved.rows[1].text)
        assertEquals("", saved.rows[1].reasoningText)
    }

    @Test
    fun aRowTooBigEvenWithoutItsTextIsTheOnlyOneLeftOut() = runTest {
        val hugeCall = JsonPrimitive("x".repeat(OfflineCache.MAX_ROW_BYTES + 1))
        val rows = listOf(
            message(1, "user"),
            message(2, "assistant").copy(toolCalls = hugeCall),
            message(3, "assistant"),
            message(4, "user"),
            message(5, "assistant"),
        )
        cache.saveTranscript(home, null, "s1", rows, rowsSessionId = "s1")

        val saved = assertNotNull(cache.savedTranscript(home, null, "s1"))
        assertEquals(listOf(1L, 3L, 4L, 5L), saved.rows.map { it.id })
    }

    @Test
    fun deletingABotForgetsOnlyItsProfilesChats() = runTest {
        cache.saveTranscript(home, "coder", "a", listOf(message(1, "user")), rowsSessionId = "a")
        cache.saveList(home, "coder", SessionListFilter.Recent, listOf(SessionSummary("a")))
        cache.saveTranscript(home, null, "b", listOf(message(1, "user")), rowsSessionId = "b")

        cache.forgetProfile(home, "coder")

        assertNull(cache.savedTranscript(home, "coder", "a"))
        assertNull(cache.savedList(home, "coder", SessionListFilter.Recent))
        assertNotNull(cache.savedTranscript(home, null, "b"))
    }

    @Test
    fun everyChatReadIsKept() = runTest {
        repeat(120) { n ->
            clock = 1_000L + n
            cache.saveTranscript(home, null, "s$n", listOf(message(1, "user")), rowsSessionId = "s$n")
        }
        repeat(120) { n -> assertNotNull(cache.savedTranscript(home, null, "s$n")) }
    }

    @Test
    fun signingOutSetsTheCopiesAsideForTheSameAccountOnly() = runTest {
        cache.bindAccount(home, "password/alice")
        cache.saveTranscript(home, null, "a", listOf(message(1, "user")), rowsSessionId = "a")
        cache.saveList(home, null, SessionListFilter.Recent, listOf(SessionSummary("a")))

        cache.setAside(home)
        assertNull(cache.savedTranscript(home, null, "a"))
        assertNull(cache.savedList(home, null, SessionListFilter.Recent))

        // Someone else signs in there: none of it.
        cache.bindAccount(home, "password/bob")
        assertNull(cache.savedTranscript(home, null, "a"))
        cache.saveTranscript(home, null, "b", listOf(message(1, "user")), rowsSessionId = "b")
        cache.setAside(home)

        // The first account again: its chats, not the other's.
        cache.bindAccount(home, "password/alice")
        assertNotNull(cache.savedTranscript(home, null, "a"))
        assertEquals(listOf("a"), cache.savedList(home, null, SessionListFilter.Recent)?.sessions?.map { it.id })
        assertNull(cache.savedTranscript(home, null, "b"))

        // Removing the gateway drops what was set aside there too.
        cache.forgetGateway(home)
        cache.bindAccount(home, "password/bob")
        assertNull(cache.savedTranscript(home, null, "b"))
    }

    @Test
    fun forgettingAChatDropsItsRowsAndItsPlaceInTheList() = runTest {
        cache.saveList(home, null, SessionListFilter.Recent, listOf(SessionSummary("a"), SessionSummary("b")))
        cache.saveTranscript(home, null, "a", listOf(message(1, "user")), rowsSessionId = "a")

        cache.forgetChat(home, null, "a")

        assertNull(cache.savedTranscript(home, null, "a"))
        assertEquals(listOf("b"), cache.savedList(home, null, SessionListFilter.Recent)?.sessions?.map { it.id })
    }

    @Test
    fun signingOutOfAGatewayForgetsOnlyItsChats() = runTest {
        cache.saveList(home, null, SessionListFilter.Recent, listOf(SessionSummary("a")))
        cache.saveTranscript(home, "coder", "a", listOf(message(1, "user")), rowsSessionId = "a")
        cache.saveList(work, null, SessionListFilter.Recent, listOf(SessionSummary("w")))

        cache.forgetGateway(home)

        assertNull(cache.savedList(home, null, SessionListFilter.Recent))
        assertNull(cache.savedTranscript(home, "coder", "a"))
        assertNotNull(cache.savedList(work, null, SessionListFilter.Recent))
    }

    @Test
    fun rowsThatNoLongerOpenAreNoSavedCopy() = runTest {
        val locked = OfflineCache(dao, object : Sealer {
            override suspend fun seal(plain: String) = plain.encodeToByteArray()
            override suspend fun open(sealed: ByteArray): String? = null
        }, EmptyCoroutineContext) { clock }
        locked.saveList(home, null, SessionListFilter.Recent, listOf(SessionSummary("a")))
        locked.saveTranscript(home, null, "a", listOf(message(1, "user")), rowsSessionId = "a")

        assertNull(locked.savedList(home, null, SessionListFilter.Recent))
        assertNull(locked.savedTranscript(home, null, "a"))
    }
}

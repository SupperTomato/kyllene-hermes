package dev.hermeskotlin.core.chats3

import dev.hermeskotlin.core.cache.InMemoryOfflineDao
import dev.hermeskotlin.core.cache.OfflineCache
import dev.hermeskotlin.core.cache.PlainSealer
import dev.hermeskotlin.core.chat.ChatMessage
import dev.hermeskotlin.core.chat.ChatState
import dev.hermeskotlin.core.gateway.GatewayUrl
import dev.hermeskotlin.core.network.ApiResult
import dev.hermeskotlin.core.network.createHttpClient
import dev.hermeskotlin.core.sessions.SessionListFilter
import dev.hermeskotlin.core.sessions.SessionMessage
import dev.hermeskotlin.core.sessions.SessionSummary
import dev.hermeskotlin.core.sessions.SessionsApi
import dev.hermeskotlin.core.settings.Chats3Prefetch
import dev.hermeskotlin.core.settings.Chats3PrefetchSettings
import dev.hermeskotlin.core.storage.InMemoryKeyValueStore
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpMethod
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonPrimitive
import kotlin.coroutines.EmptyCoroutineContext
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

class Chats3CoreTest {
    private val url = GatewayUrl.parse("https://hermes.example.ts.net")
    private val json = headersOf(HttpHeaders.ContentType, "application/json")

    @Test
    fun theAggregatedRouteTagsEachRowWithItsProfileNewestFirst() = runTest {
        var query = ""
        val api = AllProfilesChatsApi(createHttpClient(MockEngine { request ->
            query = request.url.encodedPath + "?" + request.url.encodedQuery
            respond(
                """{"sessions":[
                    {"id":"a","title":"Old","last_active":100.0,"profile":"default"},
                    {"id":"b","title":"New","last_active":300.0,"profile":"coder","unread":true},
                    {"id":"c","title":"No profile","last_active":200.0}
                   ],"errors":[{"profile":"broken","error":"locked"}],"total":3}""",
                HttpStatusCode.OK, json,
            )
        }))
        val page = assertIs<ApiResult.Success<AllProfilesPage>>(api.list(url)).value
        assertTrue(query.startsWith("/api/profiles/sessions?"))
        assertTrue("profile=all" in query && "order=recent" in query && "archived=exclude" in query)
        assertEquals(listOf("coder/b", "default/a"), page.chats.map { it.key })
        assertEquals(listOf("broken"), page.failedProfiles)
    }

    @Test
    fun aGatewayWithoutTheRouteIsReadOneProfileAtATime() = runTest {
        val asked = mutableListOf<String?>()
        val api = AllProfilesChatsApi(createHttpClient(MockEngine { request ->
            if (request.url.encodedPath == "/api/profiles/sessions") return@MockEngine respond("""{"detail":"Not Found"}""", HttpStatusCode.NotFound, json)
            val profile = request.url.parameters["profile"]
            asked += profile
            val at = if (profile == "coder") 50.0 else 10.0
            respond("""{"sessions":[{"id":"$profile-1","last_active":$at}],"total":1}""", HttpStatusCode.OK, json)
        }))
        val page = assertIs<ApiResult.Success<AllProfilesPage>>(api.list(url) { listOf("default", "coder") }).value
        assertEquals(setOf("default", "coder"), asked.filterNotNull().toSet())
        assertEquals(listOf("coder/coder-1", "default/default-1"), page.chats.map { it.key })
    }

    @Test
    fun rowStatesAndFilters() {
        val chat = ProfiledChat("p", SessionSummary("x", unread = true))
        assertEquals(AllProfilesState.NeedsYou, allProfilesState(chat, running = true, waiting = true))
        assertEquals(AllProfilesState.Working, allProfilesState(chat, running = true, waiting = false))
        assertEquals(AllProfilesState.NewReply, allProfilesState(chat, running = false, waiting = false))
        val quiet = ProfiledChat("p", SessionSummary("y"))
        assertEquals(AllProfilesState.Ready, allProfilesState(quiet, running = false, waiting = false))
        assertTrue(AllProfilesFilter.Unread.keeps(chat, AllProfilesState.NewReply))
        assertFalse(AllProfilesFilter.Active.keeps(quiet, AllProfilesState.Ready))
        assertTrue(AllProfilesFilter.Active.keeps(ProfiledChat("p", SessionSummary("z", isActive = true)), AllProfilesState.Ready))
    }

    @Test
    fun savedMessagesKeepACopyAndComeBackAfterUndo() = runTest {
        val store = SavedMessagesStore(InMemoryKeyValueStore()) { 5L }
        val saved = store.save(url.value, null, "s1", "Recipes", "row-4", "assistant", "Bake at 200 degrees\nfor 20 minutes")
        assertEquals(saved, store.save(url.value, null, "s1", "Recipes", "row-4", "assistant", "changed"))
        assertTrue(store.isSaved(url.value, "s1", "row-4"))
        assertEquals("Bake at 200 degrees", saved.preview)
        assertEquals(listOf(saved), searchSavedMessages(store.saved.value, url.value, "bake MINUTES"))
        assertEquals(emptyList(), searchSavedMessages(store.saved.value, url.value, "bake soup"))
        assertEquals(emptyList(), searchSavedMessages(store.saved.value, "https://other", "bake"))
        val removed = store.remove(saved.id)
        assertEquals(saved, removed)
        assertTrue(store.saved.value.isEmpty())
        store.restore(saved)
        assertEquals(listOf(saved), store.saved.value)
    }

    @Test
    fun theDevicesCopyOfChatsIsSearchedWithoutTheGateway() = runTest {
        val cache = OfflineCache(InMemoryOfflineDao(), PlainSealer, EmptyCoroutineContext) { 1_000L }
        cache.saveList(url, null, SessionListFilter.Recent, listOf(SessionSummary("s1", title = "Garden plans")))
        cache.saveTranscript(
            url, null, "s1",
            listOf(
                SessionMessage(id = 1, role = "user", content = JsonPrimitive("When should I plant tomatoes?"), timestamp = 10.0),
                SessionMessage(id = 2, role = "assistant", content = JsonPrimitive("Plant tomatoes after the last frost."), timestamp = 11.0),
                SessionMessage(id = 3, role = "tool", content = JsonPrimitive("tomatoes tool output"), timestamp = 12.0),
            ),
            "s1",
        )
        val hits = CachedChatSearch(cache).search(url, null, "tomatoes frost")
        assertEquals(1, hits.size)
        assertEquals("row-2", hits.single().messageKey)
        assertEquals("Garden plans", hits.single().title)
        val byTitle = CachedChatSearch(cache).search(url, null, "garden")
        assertNull(byTitle.single().messageKey)
        assertEquals(emptyList(), CachedChatSearch(cache).search(url, "other", "tomatoes"))
    }

    @Test
    fun aPrivateProfilesChatsAreNotWrittenToTheDevice() = runTest {
        val cache = OfflineCache(InMemoryOfflineDao(), PlainSealer, EmptyCoroutineContext) { 1_000L }
        val guard = PrivateProfilesGuard { listOf("secret") }
        cache.skipsProfile = { _, profile -> guard.isPrivate(profile) }
        cache.saveList(url, "secret", SessionListFilter.Recent, listOf(SessionSummary("s")))
        cache.saveTranscript(url, "secret", "s", listOf(SessionMessage(id = 1, role = "user", content = JsonPrimitive("hi"))), "s")
        assertNull(cache.savedList(url, "secret", SessionListFilter.Recent))
        assertNull(cache.savedTranscript(url, "secret", "s"))
        cache.saveList(url, null, SessionListFilter.Recent, listOf(SessionSummary("t")))
        assertEquals(listOf("t"), cache.savedList(url, null, SessionListFilter.Recent)?.sessions?.map { it.id })
        assertTrue(PrivateProfilesGuard { listOf("default") }.isPrivate(null))
        assertFalse(PrivateProfilesGuard { emptyList() }.isPrivate("secret"))
    }

    @Test
    fun pinsFindTheirMessageByKeyOrByItsOpening() = runTest {
        val store = PinnedMessagesStore(InMemoryKeyValueStore()) { 1L }
        val chat = chatPinKey(url.value, null, "s1")
        val live = ChatMessage.Assistant(key = "live-3", text = "The address is 12 Main Street")
        store.toggle(chat, live)
        val pins = store.pins.value.getValue(chat)
        // Reloaded, the reply has its stored row's key.
        val reloaded = listOf(ChatMessage.User("row-1", "where?"), ChatMessage.Assistant(key = "row-2", text = "The address is 12 Main Street"))
        assertEquals(listOf(1), resolvePins(pins, reloaded).map { it.second })
        store.toggle(chat, reloaded[1])
        assertNull(store.pins.value[chat])
        // A streaming reply can't be pinned yet.
        store.toggle(chat, ChatMessage.Assistant(key = "live-4", text = "Typing", streaming = true))
        assertNull(store.pins.value[chat])
    }

    @Test
    fun briefsAreFoundByFolderAndBecomeTheInstruction() = runTest {
        val briefs = ProjectBriefs(InMemoryKeyValueStore())
        briefs.set(url.value, "/work/repo/", ProjectBrief(instructions = "  Answer as a reviewer. ", skills = listOf("git", " ", "git")))
        val brief = briefs.briefFor(url.value, "/work/repo")!!
        assertEquals("Answer as a reviewer.", brief.instructions)
        assertEquals(listOf("git"), brief.skills)
        val text = projectBriefInstruction(brief)!!
        assertTrue(text.startsWith(PROJECT_BRIEF_PREFACE))
        assertTrue("Answer as a reviewer." in text && "git" in text)
        assertNull(briefs.briefFor(url.value, "/elsewhere"))
        assertNull(projectBriefInstruction(ProjectBrief(model = "m")))
        assertEquals("a\n\nb", joinInstructions("a", "b"))
        assertEquals("b", joinInstructions(" ", "b"))
        assertEquals(listOf("a", "b"), parseBriefSkills("a, b\n a"))
        briefs.set(url.value, "/work/repo", ProjectBrief())
        assertNull(briefs.briefFor(url.value, "/work/repo"))
    }

    @Test
    fun temporaryChatsAreDeletedWhenLeftAndKeptWhenTheDeleteFails() = runTest {
        var failDeletes = true
        val deleted = mutableListOf<String>()
        val client = createHttpClient(MockEngine { request ->
            when {
                request.url.encodedPath.endsWith("/mutation-snapshot") -> respond("""{"detail":"Not Found"}""", HttpStatusCode.NotFound, json)
                request.method == HttpMethod.Delete && failDeletes -> respond("""{"detail":"session_busy"}""", HttpStatusCode.Conflict, json)
                request.method == HttpMethod.Delete -> {
                    deleted += request.url.encodedPath
                    respond("""{"ok":true}""", HttpStatusCode.OK, json)
                }
                else -> respond("{}", HttpStatusCode.OK, json)
            }
        })
        val temps = TemporaryChats(InMemoryKeyValueStore(), SessionsApi(client), null)
        temps.arm(7, true)
        temps.adopt(8, url.value, null, "other")
        assertFalse(temps.isTemporary(url.value, "other"))
        temps.adopt(7, url.value, null, "s1")
        assertNull(temps.armed.value)
        assertTrue(temps.isTemporary(url.value, "s1"))
        assertEquals(TemporaryLeave.NotTemporary, temps.leave(url, "elsewhere"))
        assertEquals(TemporaryLeave.KeptAfterFailure, temps.leave(url, "s1"))
        assertTrue(temps.isTemporary(url.value, "s1"))
        failDeletes = false
        temps.sweep(url)
        assertEquals(listOf("/api/sessions/s1"), deleted)
        assertFalse(temps.isTemporary(url.value, "s1"))
    }

    @Test
    fun folderMarksAndRecents() = runTest {
        val marks = WorkingFolderMarks(InMemoryKeyValueStore())
        marks.toggleFavourite(url.value, "/a/")
        marks.used(url.value, "/b")
        marks.used(url.value, "/c")
        marks.used(url.value, "/b/")
        assertEquals(listOf("/a"), marks.of(url.value).favourites)
        assertEquals(listOf("/b", "/c"), marks.of(url.value).recents)
        marks.toggleFavourite(url.value, "/a")
        assertEquals(emptyList(), marks.of(url.value).favourites)
        val nine = (1..9).fold(emptyList<String>()) { r, i -> withRecentFolder(r, "/$i") }
        assertEquals((4..9).map { "/$it" }.reversed(), nine)
        assertEquals("repo", folderChipName("/home/me/repo/"))
    }

    @Test
    fun prefetchTakesPinnedAndTheNewestOthersAndSkipsFreshCopies() {
        val list = listOf(
            SessionSummary("p1", pinned = true, lastActive = 100.0),
            SessionSummary("p2", pinned = true, lastActive = 50.0),
            SessionSummary("old-archived", pinned = true, archived = true, lastActive = 999.0),
        ) + (1..8).map { SessionSummary("r$it", lastActive = it.toDouble()) }
        assertEquals(emptyList(), prefetchPlan(list, Chats3Prefetch.Off, emptyMap()))
        assertEquals(listOf("p1", "p2"), prefetchPlan(list, Chats3Prefetch.Pinned, emptyMap()).map { it.id })
        assertEquals(listOf("p1", "p2", "r8", "r7", "r6", "r5", "r4"), prefetchPlan(list, Chats3Prefetch.PinnedAndRecent, emptyMap()).map { it.id })
        // p1's copy was saved after its last activity (100 s): skipped. p2's before (50 s): read.
        assertEquals(listOf("p2"), prefetchPlan(list, Chats3Prefetch.Pinned, mapOf("p1" to 100_001L, "p2" to 49_000L)).map { it.id })
        val settings = Chats3PrefetchSettings(wifi = Chats3Prefetch.PinnedAndRecent)
        assertEquals(Chats3Prefetch.PinnedAndRecent, settings.policyFor(unmetered = true))
        assertEquals(Chats3Prefetch.Off, settings.policyFor(unmetered = false))
        assertTrue(settings.enabled && settings.wifiOnly)
    }

    @Test
    fun tagsDashboardLinkAndPause() {
        assertEquals(listOf("work", "home-lab"), chatTitleTags("Fix #Work router #home-lab #work"))
        assertEquals(emptyList(), chatTitleTags("see https://x.test/#anchor and issue#4"))
        assertEquals("Fix router", titleWithoutTags("Fix #work router"))
        assertEquals(tagColourIndex("Work", 6), tagColourIndex("work", 6))
        assertEquals("https://hermes.example.ts.net/chat?resume=abc%20d", dashboardChatUrl(url, "abc d"))
        assertEquals("https://hermes.example.ts.net/chat?resume=s&profile=coder", dashboardChatUrl(url, "s", "coder"))
        assertFalse(freshAfterPause(0, 10.0, 10_000_000))
        assertTrue(freshAfterPause(30, 10.0, 10_000 + 30 * 60_000L))
        assertFalse(freshAfterPause(30, 10.0, 10_000 + 29 * 60_000L))
        assertFalse(freshAfterPause(30, 10.0, 10_000_000, running = true))
        assertFalse(freshAfterPause(30, null, 10_000_000))
        val state = ChatState(messages = listOf(ChatMessage.User("row-1", "hi", timestamp = 5.0), ChatMessage.Assistant(key = "row-2", text = "yo", timestamp = 9.0)))
        assertEquals(9.0, lastActivityAt(state))
    }

    @Test
    fun tabsOpenOnceMoveAndCap() = runTest {
        val tabs = OpenChatTabs(InMemoryKeyValueStore())
        val a = ChatTab(url.value, null, "a", "A")
        val b = ChatTab(url.value, null, "b", "B")
        tabs.opened(a)
        tabs.opened(b)
        tabs.opened(a.copy(title = "A2"))
        assertEquals(listOf("A2", "B"), tabs.tabs.value.map { it.title })
        tabs.move(b, 0)
        assertEquals(listOf("b", "a"), tabs.tabs.value.map { it.sessionId })
        tabs.close(a)
        assertEquals(listOf("b"), tabs.tabs.value.map { it.sessionId })
        val many = (1..20).fold(emptyList<ChatTab>()) { list, i -> withOpenedTab(list, ChatTab(url.value, null, "$i")) }
        assertEquals(OpenChatTabs.MAX_TABS, many.size)
        assertEquals("20", many.last().sessionId)
    }
}

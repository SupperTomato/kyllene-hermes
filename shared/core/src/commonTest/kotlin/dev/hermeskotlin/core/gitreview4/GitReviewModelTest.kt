package dev.hermeskotlin.core.gitreview4

import dev.hermeskotlin.core.gateway.*
import dev.hermeskotlin.core.network.createHttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.engine.mock.toByteArray
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpMethod
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.withContext
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** The Git review sheet's model against a fake gateway: routes, bodies, phases and the confirm dialogs' plans. */
class GitReviewModelTest {

    private val url = GatewayUrl.parse("https://hermes.fixture.example")
    private val folder = "/home/dev/project"
    private val json = headersOf(HttpHeaders.ContentType, "application/json")

    private class Seen(val method: HttpMethod, val path: String, val query: String, val body: String) {
        fun json(): JsonObject = Json.parseToJsonElement(body).jsonObject
    }

    /** A fake gateway answering by route; [answers] maps a path to (status, body). */
    private fun TestScope.model(seen: MutableList<Seen>, answers: Map<String, Pair<HttpStatusCode, String>>): GitReviewModel {
        val client = createHttpClient(MockEngine { request ->
            seen += Seen(request.method, request.url.encodedPath, request.url.encodedQuery, request.body.toByteArray().decodeToString())
            val (status, body) = answers[request.url.encodedPath] ?: (HttpStatusCode.OK to """{"ok":true}""")
            respond(body, status, json)
        })
        return GitReviewModel(GitReviewApi(client), this).also { models += it }
    }

    private val models = mutableListOf<GitReviewModel>()

    /** The mock engine answers on its own threads: let it, until every model has nothing left to do. */
    private suspend fun TestScope.settle() {
        repeat(400) {
            advanceUntilIdle()
            if (models.all { it.idle }) return
            withContext(Dispatchers.Default) { delay(5) }
        }
        advanceUntilIdle()
    }

    private val stockStatus = """{"branch":"feature","defaultBranch":"main","detached":false,"ahead":2,"behind":0,
        "staged":0,"unstaged":2,"untracked":1,"conflicted":0,"changed":3,"added":12,"removed":4,
        "files":[{"path":"src/a.kt","staged":false,"unstaged":true,"untracked":false,"conflicted":false},
                 {"path":"src/b.kt","staged":false,"unstaged":true,"untracked":false,"conflicted":false},
                 {"path":"notes.txt","staged":false,"unstaged":true,"untracked":true,"conflicted":false}]}"""

    private val patchedStatus = stockStatus.trimEnd('}') +
        ""","upstream":"origin/feature","pushRemote":"origin","confirmedShip":true,"remotes":[{"name":"origin","url":"https://git.fixture.example/team/project.git"}]}"""

    private val list = """{"files":[{"path":"notes.txt","added":5,"removed":0,"status":"?","staged":false},
        {"path":"src/a.kt","added":4,"removed":3,"status":"M","staged":false},
        {"path":"src/b.kt","added":3,"removed":1,"status":"M","staged":false}],"base":null}"""

    private fun routes(status: String = stockStatus) = mapOf(
        "/api/git/status" to (HttpStatusCode.OK to status),
        "/api/git/review/list" to (HttpStatusCode.OK to list),
        "/api/git/review/ship-info" to (HttpStatusCode.OK to """{"ghReady":true,"pr":null}"""),
    )

    @Test
    fun readsStatusChangesAndShipInfoForTheFolder() = runTest {
        val seen = mutableListOf<Seen>()
        val model = model(seen, routes(patchedStatus))
        model.open(url, folder)
        settle()

        val state = model.state.value
        assertEquals(GitReviewPhase.Ready, state.phase)
        assertEquals("feature", state.status?.branch)
        assertEquals(listOf("notes.txt", "src/a.kt", "src/b.kt"), state.files?.map { it.path })
        assertEquals(true, state.ship?.ghReady)
        assertEquals(listOf("/api/git/status", "/api/git/worktrees", "/api/git/review/list", "/api/git/review/ship-info"), seen.map { it.path })
        assertTrue(seen.all { it.method == HttpMethod.Get })
        assertTrue(seen.first().query.startsWith("path=") && "project" in seen.first().query)
        assertTrue("scope=uncommitted" in seen.first { it.path == "/api/git/review/list" }.query)
    }

    @Test
    fun theStockGatewayCantNameThePushRemote() = runTest {
        val model = model(mutableListOf(), routes())
        model.open(url, folder)
        settle()
        assertEquals(GitPushTarget.NeedsPatch, model.state.value.pushTarget)
    }

    @Test
    fun thePatchedGatewayNamesRemoteAndUrl() = runTest {
        val model = model(mutableListOf(), routes(patchedStatus))
        model.open(url, folder)
        settle()
        val target = assertIs<GitPushTarget.Known>(model.state.value.pushTarget)
        assertEquals("origin", target.remote)
        assertEquals("https://git.fixture.example/team/project.git", target.url)
        assertEquals("feature", target.branch)
        assertEquals("origin/feature", target.upstream)
    }

    @Test
    fun pushTargetCoversDetachedAndMissingRemotes() {
        val remotes = listOf(GitRemote("origin", "https://git.fixture.example/r.git"))
        assertEquals(GitPushTarget.Detached, GitStatus(detached = true, remotes = remotes, confirmedShip = true).pushTarget())
        assertEquals(GitPushTarget.Detached, GitStatus(branch = "main", pushRemote = null, remotes = remotes, confirmedShip = true).pushTarget())
        assertEquals(GitPushTarget.NoRemote("origin"), GitStatus(branch = "main", pushRemote = "origin", remotes = emptyList(), confirmedShip = true).pushTarget())
        assertEquals(GitPushTarget.NoRemote("fork"), GitStatus(branch = "main", pushRemote = "fork", remotes = remotes, confirmedShip = true).pushTarget())
    }

    @Test
    fun phasesForNoFolderNoRoutesNotRepoAndFailure() = runTest {
        val seen = mutableListOf<Seen>()
        val noFolder = model(seen, routes())
        noFolder.open(url, "  ")
        settle()
        assertEquals(GitReviewPhase.NoFolder, noFolder.state.value.phase)
        assertTrue(seen.isEmpty())

        val old = model(seen, mapOf("/api/git/status" to (HttpStatusCode.NotFound to """{"detail":"Not Found"}""")))
        old.open(url, folder)
        settle()
        assertEquals(GitReviewPhase.NoRoutes, old.state.value.phase)

        val plain = model(seen, mapOf("/api/git/status" to (HttpStatusCode.OK to "null")))
        plain.open(url, folder)
        settle()
        assertEquals(GitReviewPhase.NotRepo, plain.state.value.phase)

        val refused = model(seen, mapOf("/api/git/status" to (HttpStatusCode.Forbidden to """{"detail":"Path is outside the allowed roots"}""")))
        refused.open(url, folder)
        settle()
        assertEquals(GitReviewPhase.Failed("Path is outside the allowed roots"), refused.state.value.phase)
    }

    @Test
    fun aCommitWithNothingStagedTakesEveryChangedFile() {
        val status = Json { ignoreUnknownKeys = true }.decodeFromString(GitStatus.serializer(), stockStatus)
        val plan = status.commitPlan()
        assertTrue(plan.stagesEverything)
        assertEquals(3, plan.count)
        assertEquals(listOf("src/a.kt", "src/b.kt", "notes.txt"), plan.files)

        val staged = status.copy(staged = 1, files = status.files.mapIndexed { i, f -> if (i == 0) f.copy(staged = true) else f })
        val only = staged.commitPlan()
        assertFalse(only.stagesEverything)
        assertEquals(1, only.count)
        assertEquals(listOf("src/a.kt"), only.files)
    }

    @Test
    fun discardDeletesUntrackedFilesAndKeepsStagedNewOnes() {
        val files = listOf(
            GitReviewFile("notes.txt", added = 5, status = "?"),
            GitReviewFile("src/a.kt", added = 4, removed = 3, status = "M"),
            GitReviewFile("src/new.kt", added = 9, status = "A", staged = true),
        )
        val all = discardPlan(files)
        assertEquals(listOf("notes.txt"), all.deleted.map { it.path })
        assertEquals(listOf("src/a.kt"), all.restored.map { it.path })
        assertEquals(listOf("src/new.kt"), all.kept.map { it.path })
        assertEquals(12, all.linesLost)

        val one = discardPlan(files, "notes.txt")
        assertEquals(1, one.deleted.size)
        assertTrue(one.restored.isEmpty())
        assertEquals(5, one.linesLost)
        assertTrue(discardPlan(files, "src/new.kt").empty)
    }

    @Test
    fun actionsSendTheirBodiesAndReadTheRepoAgain() = runTest {
        val seen = mutableListOf<Seen>()
        val model = model(seen, routes(patchedStatus))
        model.open(url, folder)
        settle()
        seen.clear()

        model.run(GitAction.Stage("src/a.kt"))
        settle()
        assertEquals("/api/git/review/stage", seen.first().path)
        assertEquals(HttpMethod.Post, seen.first().method)
        assertEquals(folder, seen.first().json()["path"]?.jsonPrimitive?.content)
        assertEquals(":(literal)src/a.kt", seen.first().json()["file"]?.jsonPrimitive?.content)
        assertEquals("/api/git/status", seen[1].path)

        seen.clear()
        model.run(GitAction.Discard(null))
        settle()
        assertEquals("/api/git/review/revert", seen.first().path)
        assertNull(seen.first().json()["file"]?.jsonPrimitive?.content?.takeIf { it != "null" })

        seen.clear()
        model.run(GitAction.Commit("Fix the parser"))
        settle()
        val commit = seen.first()
        assertEquals("/api/git/review/commit", commit.path)
        assertEquals("Fix the parser", commit.json()["message"]?.jsonPrimitive?.content)
        // A commit never pushes on its own: pushing asks separately and names the remote.
        assertEquals(false, commit.json()["push"]?.jsonPrimitive?.boolean ?: false)
        assertEquals(GitNotice.Committed, model.state.value.notice)

        seen.clear()
        model.run(GitAction.Push(assertIs<GitPushTarget.Known>(model.state.value.pushTarget)))
        settle()
        assertEquals("/api/git/review/push", seen.first().path)
        assertEquals("origin", seen.first().json()["remote"]?.jsonPrimitive?.content)
        assertEquals("feature", seen.first().json()["branch"]?.jsonPrimitive?.content)
        assertEquals("https://git.fixture.example/team/project.git", seen.first().json()["url"]?.jsonPrimitive?.content)
        assertEquals(GitNotice.Pushed("origin"), model.state.value.notice)
    }

    @Test
    fun gitsOwnErrorReachesTheSheet() = runTest {
        val answers = routes() + ("/api/git/review/commit" to (HttpStatusCode.BadRequest to """{"detail":"Author identity unknown"}"""))
        val model = model(mutableListOf(), answers)
        model.open(url, folder)
        settle()
        model.run(GitAction.Commit("x"))
        settle()
        assertEquals("Author identity unknown", model.state.value.error)
        assertNull(model.state.value.notice)
        assertNull(model.state.value.busy)
    }

    @Test
    fun aLowDiskWorktreeAsksBeforeGoingAhead() = runTest {
        val seen = mutableListOf<Seen>()
        val answers = routes() + ("/api/git/worktree/add" to (HttpStatusCode.InsufficientStorage to
            """{"detail":{"code":"worktree_low_disk","message":"Only 1 GB free."}}"""))
        val model = model(seen, answers)
        model.open(url, folder)
        settle()

        model.run(GitAction.AddWorktree("try-it"))
        settle()
        assertEquals(GitAction.AddWorktree("try-it"), model.state.value.lowDiskWorktree)
        assertNull(model.state.value.error)

        seen.clear()
        model.run(GitAction.AddWorktree("try-it", ignoreDiskSpace = true))
        settle()
        val add = seen.first()
        assertEquals("/api/git/worktree/add", add.path)
        assertEquals("try-it", add.json()["name"]?.jsonPrimitive?.content)
        assertEquals(true, add.json()["ignoreDiskSpace"]?.jsonPrimitive?.boolean)
    }

    @Test
    fun diffsAreReadOncePerFileAndSide() = runTest {
        val seen = mutableListOf<Seen>()
        val answers = routes() + ("/api/git/review/diff" to (HttpStatusCode.OK to """{"diff":"@@ -1 +1 @@\n-a\n+b\n"}"""))
        val model = model(seen, answers)
        model.open(url, folder)
        settle()
        seen.clear()

        model.loadDiff("src/a.kt", staged = false)
        model.loadDiff("src/a.kt", staged = false)
        model.loadDiff("src/a.kt", staged = true)
        settle()
        assertEquals(2, seen.size)
        assertTrue("staged=true" in seen[1].query)
        assertFalse("staged" in seen[0].query)
        assertEquals("@@ -1 +1 @@\n-a\n+b\n", model.state.value.diffs[GitReviewModel.diffKey("src/a.kt", false)]?.text)
    }

    @Test
    fun branchesAndWorktreesAreReadWhenTheirTabOpens() = runTest {
        val seen = mutableListOf<Seen>()
        val answers = routes() +
            ("/api/git/branches" to (HttpStatusCode.OK to """{"branches":[{"name":"main","checkedOut":true,"isDefault":true,"isRemote":false,"worktreePath":"/home/dev/project"},{"name":"origin/feature","isRemote":true}]}""")) +
            ("/api/git/worktrees" to (HttpStatusCode.OK to """{"worktrees":[{"path":"/home/dev/project","branch":"main","isMain":true,"detached":false,"locked":false}]}"""))
        val model = model(seen, answers)
        model.open(url, folder)
        settle()
        assertTrue(seen.none { it.path == "/api/git/branches" })

        model.loadBranches()
        model.loadWorktrees()
        settle()
        assertEquals(listOf("main", "origin/feature"), model.state.value.branches?.map { it.name })
        assertEquals(true, model.state.value.worktrees?.single()?.isMain)

        seen.clear()
        model.run(GitAction.SwitchBranch("main"))
        settle()
        assertEquals("/api/git/branch/switch", seen.first().path)
        assertEquals("main", seen.first().json()["branch"]?.jsonPrimitive?.content)
        // Tabs already read are read again after the action.
        assertTrue(seen.any { it.path == "/api/git/branches" })
        assertTrue(seen.any { it.path == "/api/git/worktrees" })
    }

    @Test
    fun aChatInASubfolderReviewsPathsFromTheWorktreeRoot() = runTest {
        val seen = mutableListOf<Seen>()
        val answers = routes() + ("/api/git/worktrees" to (HttpStatusCode.OK to
            """{"worktrees":[{"path":"$folder","branch":"main","isMain":true}]}"""))
        val model = model(seen, answers)
        model.open(url, "$folder/docs")
        settle()
        model.run(GitAction.Stage("src/a.kt"))
        settle()
        val request = seen.first { it.path == "/api/git/review/stage" }
        assertEquals(folder, request.json()["path"]?.jsonPrimitive?.content)
        assertEquals(":(literal)src/a.kt", request.json()["file"]?.jsonPrimitive?.content)
    }

    @Test
    fun aWorktreeGitWontRemoveIsOfferedForAForcedRemoval() = runTest {
        val seen = mutableListOf<Seen>()
        val answers = routes() + ("/api/git/worktree/remove" to (HttpStatusCode.BadRequest to
            """{"detail":"fatal: '/home/dev/project/.worktrees/x' contains modified or untracked files, use --force to delete it"}"""))
        val model = model(seen, answers)
        model.open(url, folder)
        settle()

        model.run(GitAction.RemoveWorktree("/home/dev/project/.worktrees/x", force = false))
        settle()
        assertEquals(GitAction.RemoveWorktree("/home/dev/project/.worktrees/x", force = false), model.state.value.refusedRemoval)
        assertTrue(model.state.value.error.orEmpty().contains("--force"))
        assertEquals(false, seen.last { it.path == "/api/git/worktree/remove" }.json()["force"]?.jsonPrimitive?.boolean ?: false)

        model.dismissMessages()
        assertNull(model.state.value.refusedRemoval)
        model.run(GitAction.RemoveWorktree("/home/dev/project/.worktrees/x", force = true))
        settle()
        assertEquals(true, seen.last { it.path == "/api/git/worktree/remove" }.json()["force"]?.jsonPrimitive?.boolean)
        // A forced removal that fails is not offered again.
        assertNull(model.state.value.refusedRemoval)
    }
}

package dev.hermeskotlin.ui.gitreview4

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Density
import androidx.compose.ui.use
import com.composeunstyled.theme.ColorScheme
import dev.hermeskotlin.core.gitreview4.GitBranch
import dev.hermeskotlin.core.gitreview4.GitDiffLoad
import dev.hermeskotlin.core.gitreview4.GitPullRequest
import dev.hermeskotlin.core.gitreview4.GitPushTarget
import dev.hermeskotlin.core.gitreview4.GitRemote
import dev.hermeskotlin.core.gitreview4.GitReviewFile
import dev.hermeskotlin.core.gitreview4.GitReviewModel
import dev.hermeskotlin.core.gitreview4.GitReviewPhase
import dev.hermeskotlin.core.gitreview4.GitReviewState
import dev.hermeskotlin.core.gitreview4.GitShipInfo
import dev.hermeskotlin.core.gitreview4.GitStatus
import dev.hermeskotlin.core.gitreview4.GitStatusFile
import dev.hermeskotlin.core.gitreview4.GitWorktree
import dev.hermeskotlin.core.settings.*
import dev.hermeskotlin.designsystem.*
import dev.hermeskotlin.designsystem.components.*
import dev.hermeskotlin.ui.LocalAppSettings
import dev.hermeskotlin.ui.SceneThread
import dev.hermeskotlin.ui.chat.LocalLunaSheetInline
import kotlinx.coroutines.CoroutineExceptionHandler
import org.jetbrains.skia.EncodedImageFormat
import java.io.File
import kotlin.test.Test
import kotlin.test.assertTrue

/**
 * The Git review sheet and its confirm dialogs from invented data, drawn to
 * `shared/ui/build/magpie-snapshots/gitreview4-*.png` in Night and Dawn at phone width (412×900) and on the
 * 340×350 cover screen.
 */
class GitReviewSnapshotTest {

    private fun snapshot(name: String, scheme: ColorScheme, widthDp: Int, heightDp: Int, content: @Composable () -> Unit): File {
        val scale = 2f
        val out = File("build/magpie-snapshots/$name.png").absoluteFile
        out.parentFile.mkdirs()
        val errors = mutableListOf<Throwable>()
        val handler = CoroutineExceptionHandler { _, e -> errors += e }
        val sceneThread = SceneThread()
        ImageComposeScene((widthDp * scale).toInt(), (heightDp * scale).toInt(), Density(scale), coroutineContext = sceneThread + handler) {
            hermesTheme(AccentPalette.Gold, HermesLook.Default)(scheme) {
                CompositionLocalProvider(
                    LocalLunaMotion provides false, LocalAccentPalette provides AccentPalette.Gold,
                    LocalAppSettings provides AppSettings(showPet = false), LocalLunaSheetInline provides true,
                ) {
                    SkyBackground(Modifier.fillMaxSize()) { content() }
                }
            }
        }.use { scene ->
            var frame = 0L
            while (frame < 8) {
                sceneThread.render(scene, frame * 100_000_000L).close()
                Thread.sleep(20)
                frame++
            }
            sceneThread.render(scene, frame * 100_000_000L).use { image ->
                requireNotNull(image.encodeToData(EncodedImageFormat.PNG)).use { out.writeBytes(it.bytes) }
            }
        }
        errors.firstOrNull()?.let { throw it }
        assertTrue(out.length() > 1000, "nothing drawn to $out")
        return out
    }

    private val modes = listOf("night" to MoonlightNight, "dawn" to MoonlightDawn)

    private fun each(name: String, cover: Boolean = true, content: @Composable () -> Unit) {
        for ((mode, scheme) in modes) {
            snapshot("gitreview4-$name-$mode", scheme, 412, 900, content)
            if (cover) snapshot("gitreview4-$name-cover-$mode", scheme, 340, 350, content)
        }
    }

    private val folder = "/home/dev/fixture-app"
    private val diff = """
        diff --git a/src/Parser.kt b/src/Parser.kt
        --- a/src/Parser.kt
        +++ b/src/Parser.kt
        @@ -12,7 +12,8 @@ class Parser {
             fun parse(line: String): Token? {
        -        if (line.isEmpty()) return null
        +        if (line.isBlank()) return null
        +        val trimmed = line.trim()
                 return Token(trimmed)
             }
    """.trimIndent()

    private val status = GitStatus(
        branch = "fix/blank-lines", defaultBranch = "main", ahead = 2, behind = 0, staged = 1, unstaged = 2, untracked = 1,
        changed = 4, added = 23, removed = 6,
        files = listOf(
            GitStatusFile("src/Parser.kt", staged = true, unstaged = false),
            GitStatusFile("src/Lexer.kt", unstaged = true),
            GitStatusFile("README.md", unstaged = true),
            GitStatusFile("notes/todo.txt", unstaged = true, untracked = true),
        ),
        upstream = "origin/fix/blank-lines", pushRemote = "origin", confirmedShip = true,
        remotes = listOf(GitRemote("origin", "https://git.fixture.example/team/fixture-app.git")),
    )

    private val files = listOf(
        GitReviewFile("README.md", added = 3, removed = 1, status = "M"),
        GitReviewFile("notes/todo.txt", added = 5, status = "?"),
        GitReviewFile("src/Lexer.kt", status = "D", removed = 40),
        GitReviewFile("src/Parser.kt", added = 2, removed = 1, status = "M", staged = true),
    )

    private val ready = GitReviewState(
        phase = GitReviewPhase.Ready, folder = folder, status = status, files = files,
        diffs = mapOf(GitReviewModel.diffKey("src/Parser.kt", true) to GitDiffLoad(text = diff)),
        ship = GitShipInfo(ghReady = true),
    )

    @Composable
    private fun Sheet(state: GitReviewState, tab: GitReviewTab = GitReviewTab.Changes, expanded: String? = null, ask: GitAsk? = null) {
        GitReviewSheetView(
            visible = true, state = state, onAction = {}, onDiff = { _, _ -> }, onTab = {}, onRefresh = {}, onDismissMessages = {},
            onOpenUrl = {}, onDismiss = {}, initialTab = tab, initiallyExpanded = expanded, initialAsk = ask,
        )
    }

    @Test
    fun changes() {
        each("changes", cover = true) { Sheet(ready, expanded = "src/Parser.kt") }
        each("changes-pr") { Sheet(ready.copy(ship = GitShipInfo(true, GitPullRequest("https://git.fixture.example/team/fixture-app/pull/42", "OPEN", 42)))) }
    }

    @Test
    fun stockGatewayAndStates() {
        each("loading") { Sheet(GitReviewState(folder = folder)) }
        each("no-folder") { Sheet(GitReviewState(phase = GitReviewPhase.NoFolder)) }
        each("needs-patch") { Sheet(ready.copy(status = status.copy(remotes = null, upstream = null, pushRemote = null))) }
        each("clean") { Sheet(ready.copy(status = status.copy(changed = 0, staged = 0, unstaged = 0, untracked = 0, files = emptyList()), files = emptyList())) }
        each("no-routes", cover = true) { Sheet(GitReviewState(phase = GitReviewPhase.NoRoutes, folder = folder)) }
        each("not-repo") { Sheet(GitReviewState(phase = GitReviewPhase.NotRepo, folder = folder)) }
        each("error") { Sheet(ready.copy(error = "error: Your local changes to the following files would be overwritten by checkout:\n\tsrc/Lexer.kt")) }
    }

    @Test
    fun branchesAndWorktrees() {
        val branches = listOf(
            GitBranch("fix/blank-lines", checkedOut = true, worktreePath = folder),
            GitBranch("main", isDefault = true),
            GitBranch("hermes/try-cache", checkedOut = true, worktreePath = "$folder/.worktrees/try-cache"),
            GitBranch("origin/release-2", isRemote = true),
        )
        val trees = listOf(
            GitWorktree(folder, "fix/blank-lines", isMain = true),
            GitWorktree("$folder/.worktrees/try-cache", "hermes/try-cache"),
        )
        each("branches") { Sheet(ready.copy(branches = branches), tab = GitReviewTab.Branches) }
        each("worktrees") { Sheet(ready.copy(worktrees = trees), tab = GitReviewTab.Worktrees) }
    }

    @Test
    fun confirmDialogs() {
        val target = GitPushTarget.Known("origin", "https://git.fixture.example/team/fixture-app.git", "fix/blank-lines", "origin/fix/blank-lines")
        val nothingStaged = ready.copy(
            status = status.copy(staged = 0, files = status.files.map { it.copy(staged = false, unstaged = true) }),
            files = files.map { it.copy(staged = false) },
        )
        each("commit-everything", cover = true) { Sheet(nothingStaged, ask = GitAsk.Commit) }
        each("commit-staged") { Sheet(ready, ask = GitAsk.Commit) }
        each("discard-all", cover = true) { Sheet(ready, ask = GitAsk.Discard(null)) }
        each("delete-file") { Sheet(ready, ask = GitAsk.Discard("notes/todo.txt")) }
        each("discard-file") { Sheet(ready, ask = GitAsk.Discard("README.md")) }
        each("push") { Sheet(ready, ask = GitAsk.Push(target)) }
        each("pull-request") { Sheet(ready, ask = GitAsk.PullRequest(target.copy(upstream = null))) }
        each("stage-all") { Sheet(ready, ask = GitAsk.Stage(null)) }
        each("stage-file") { Sheet(ready, ask = GitAsk.Stage("README.md")) }
        each("unstage-all") { Sheet(ready, ask = GitAsk.Unstage(null)) }
        each("unstage-file") { Sheet(ready, ask = GitAsk.Unstage("src/Parser.kt")) }
        each("remove-worktree") { Sheet(ready, tab = GitReviewTab.Worktrees, ask = GitAsk.RemoveWorktree("$folder/.worktrees/try-cache")) }
        each("low-disk") {
            Sheet(ready.copy(lowDiskWorktree = dev.hermeskotlin.core.gitreview4.GitAction.AddWorktree("try-cache")), tab = GitReviewTab.Worktrees)
        }
        each("switch") { Sheet(ready, tab = GitReviewTab.Branches, ask = GitAsk.Switch("main")) }
        each("add-worktree") { Sheet(ready, tab = GitReviewTab.Worktrees, ask = GitAsk.AddWorktree) }
        each("force-remove") {
            Sheet(
                ready.copy(
                    worktrees = emptyList(),
                    error = "fatal: '$folder/.worktrees/try-cache' contains modified or untracked files, use --force to delete it",
                    refusedRemoval = dev.hermeskotlin.core.gitreview4.GitAction.RemoveWorktree("$folder/.worktrees/try-cache", force = false),
                ),
                tab = GitReviewTab.Worktrees,
            )
        }
    }
}

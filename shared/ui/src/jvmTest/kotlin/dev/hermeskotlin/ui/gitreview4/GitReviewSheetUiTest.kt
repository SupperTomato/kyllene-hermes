package dev.hermeskotlin.ui.gitreview4

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.runComposeUiTest
import dev.hermeskotlin.core.gitreview4.GitAction
import dev.hermeskotlin.core.gitreview4.GitRemote
import dev.hermeskotlin.core.gitreview4.GitReviewFile
import dev.hermeskotlin.core.gitreview4.GitReviewPhase
import dev.hermeskotlin.core.gitreview4.GitReviewState
import dev.hermeskotlin.core.gitreview4.GitShipInfo
import dev.hermeskotlin.core.gitreview4.GitStatus
import dev.hermeskotlin.core.gitreview4.GitStatusFile
import dev.hermeskotlin.core.gitreview4.GitPushTarget
import dev.hermeskotlin.core.gitreview4.pushTarget
import dev.hermeskotlin.designsystem.*
import dev.hermeskotlin.ui.chat.LocalLunaSheetInline
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** Nothing in the Git review sheet changes the repo or reaches a remote until its confirm dialog is answered. */
@OptIn(ExperimentalTestApi::class)
class GitReviewSheetUiTest {

    private val status = GitStatus(
        branch = "fix/blank-lines", defaultBranch = "main", ahead = 1, unstaged = 2, untracked = 1, changed = 3,
        files = listOf(
            GitStatusFile("README.md", unstaged = true),
            GitStatusFile("notes/todo.txt", unstaged = true, untracked = true),
            GitStatusFile("src/Parser.kt", unstaged = true),
        ),
        upstream = "origin/fix/blank-lines", pushRemote = "origin", confirmedShip = true,
        remotes = listOf(GitRemote("origin", "https://git.fixture.example/team/app.git")),
    )

    private val files = listOf(
        GitReviewFile("README.md", added = 3, removed = 1, status = "M"),
        GitReviewFile("notes/todo.txt", added = 5, status = "?"),
        GitReviewFile("src/Parser.kt", added = 2, removed = 1, status = "M"),
    )

    private val ready = GitReviewState(phase = GitReviewPhase.Ready, folder = "/home/dev/app", status = status, files = files, ship = GitShipInfo(ghReady = true))

    private fun androidx.compose.ui.test.ComposeUiTest.show(state: GitReviewState, actions: MutableList<GitAction>) {
        setContent {
            HermesTheme {
                CompositionLocalProvider(LocalLunaSheetInline provides true) {
                    GitReviewSheetView(
                        visible = true, state = state, onAction = { actions += it }, onDiff = { _, _ -> }, onTab = {}, onRefresh = {},
                        onDismissMessages = {}, onOpenUrl = {}, onDismiss = {},
                    )
                }
            }
        }
    }

    @Test
    fun discardAllSaysWhatIsDeletedAndWaitsForTheConfirm() = runComposeUiTest {
        val actions = mutableListOf<GitAction>()
        show(ready, actions)
        onNodeWithText("Discard all").performScrollTo().performClick()
        onNodeWithText("Discard all changes?").assertExists()
        onNodeWithText("This can’t be undone").assertExists()
        onNodeWithText("New files deleted").assertExists()
        onNodeWithText("New files are deleted for good", substring = true).assertExists()
        onNodeWithText("Lines lost").assertExists()
        // Lines lost: README.md's 4, src/Parser.kt's 3 and the new notes/todo.txt's 5.
        onNodeWithText("12", useUnmergedTree = true).assertExists()
        assertTrue(onAllNodes(hasText("notes/todo.txt"), useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty())
        assertTrue(actions.isEmpty())
        onNode(hasText("Discard 3 files") and hasClickAction()).performClick()
        assertEquals(listOf<GitAction>(GitAction.Discard(null)), actions)
    }

    @Test
    fun aCommitWithNothingStagedSaysEveryFileGoesInAndNeedsAMessage() = runComposeUiTest {
        val actions = mutableListOf<GitAction>()
        show(ready, actions)
        onNode(hasText("Commit") and hasClickAction()).performClick()
        onNodeWithText("Nothing is staged, so this stages every changed file, new files included, and commits them all.").assertExists()
        onNode(hasText("Commit 3 files") and hasClickAction()).assertIsNotEnabled()
        onNode(hasSetTextAction()).performTextInput("Trim blank lines")
        onNode(hasText("Commit 3 files") and hasClickAction()).performClick()
        assertEquals(listOf<GitAction>(GitAction.Commit("Trim blank lines")), actions)
    }

    @Test
    fun pushNamesTheRemoteBeforeItGoes() = runComposeUiTest {
        val actions = mutableListOf<GitAction>()
        show(ready, actions)
        onNodeWithText("Push").performClick()
        onNodeWithText("Push this branch?").assertExists()
        onNodeWithText("origin").assertExists()
        onNodeWithText("https://git.fixture.example/team/app.git").assertExists()
        assertTrue(actions.isEmpty())
        onNode(hasText("Push to origin") and hasClickAction()).performClick()
        assertEquals(listOf<GitAction>(GitAction.Push(status.pushTarget() as GitPushTarget.Known)), actions)
    }

    @Test
    fun withoutThePatchPushAndPullRequestsStayOff() = runComposeUiTest {
        val actions = mutableListOf<GitAction>()
        show(ready.copy(status = status.copy(remotes = null, upstream = null, pushRemote = null)), actions)
        onNodeWithText("Push").assertIsNotEnabled()
        onNodeWithText("Open pull request").assertIsNotEnabled()
        onNodeWithText("stay off until the gateway has the patch port4-gitreview4", substring = true).assertExists()
    }
}

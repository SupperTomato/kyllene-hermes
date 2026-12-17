package dev.hermeskotlin.ui.sessions

import dev.hermeskotlin.core.sessions.SessionSummary
import kotlin.test.Test
import kotlin.test.assertEquals

class BranchNestingTest {
    private fun drawn(rows: List<SessionSummary>) = nestBranches(rows).map { (if (it.nested) "  " else "") + it.session.id }

    @Test
    fun aBranchFollowsItsParentIndented() {
        val rows = listOf(
            SessionSummary("branch", parentSessionId = "root"),
            SessionSummary("other"),
            SessionSummary("root"),
        )
        assertEquals(listOf("other", "root", "  branch"), drawn(rows))
    }

    @Test
    fun aParentNotListedOrInTheChatsOwnLineageLeavesItInPlace() {
        val rows = listOf(
            SessionSummary("a", parentSessionId = "gone"),
            // Compressed: its parent is its own earlier segment.
            SessionSummary("b", parentSessionId = "b0", lineageRootId = "b0", lineageIds = listOf("b0", "b")),
        )
        assertEquals(listOf("a", "b"), drawn(rows))
    }

    @Test
    fun aBranchOfACompressedChatFindsItByItsLineage() {
        val rows = listOf(
            SessionSummary("tip", lineageRootId = "seg0", lineageIds = listOf("seg0", "tip")),
            SessionSummary("branch", parentSessionId = "seg0"),
        )
        assertEquals(listOf("tip", "  branch"), drawn(rows))
    }

    @Test
    fun aCycleLosesNoChat() {
        val rows = listOf(SessionSummary("x", parentSessionId = "y"), SessionSummary("y", parentSessionId = "x"))
        assertEquals(setOf("x", "y"), nestBranches(rows).map { it.session.id }.toSet())
    }
}

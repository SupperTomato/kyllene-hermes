package dev.hermeskotlin.core.replycards

import dev.hermeskotlin.core.chat.ToolActivity
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

class TurnFileChangesTest {
    private fun tool(id: String, name: String, diff: String? = null, input: String? = null) = ToolActivity(id, name, diff = diff, input = input, completed = true)

    @Test
    fun aggregatesDiffsAcrossTheTurn() {
        val diff1 = "--- a/src/A.kt\n+++ b/src/A.kt\n@@ -1,3 +1,4 @@\n line\n-old\n+new\n+more\n--- removed line that looks like a header\n"
        val summary = TurnFileChanges.summarize(listOf(
            tool("1", "patch", diff = "--- a/src/A.kt\n+++ b/src/A.kt\n@@ -1,2 +1,2 @@\n-old\n+new\n"),
            tool("2", "write_file", diff = "--- /dev/null\n+++ b/new.md\n@@ -0,0 +1,2 @@\n+a\n+b\n"),
            tool("3", "patch", diff = "--- a/src/A.kt\n+++ b/src/A.kt\n@@ -5,3 +5,2 @@\n ctx\n--- gone\n ctx\n"),
            tool("4", "terminal", diff = diff1),
        ))!!
        assertEquals(listOf("src/A.kt", "new.md"), summary.files.map { it.path })
        val a = summary.files[0]
        assertEquals(1, a.added)
        assertEquals(2, a.removed)
        assertEquals("3", a.toolId)
        assertEquals(TurnFileChanges.Action.Added, summary.files[1].action)
        assertEquals(3, summary.added)
    }

    @Test
    fun writesWithoutDiffsUseTheirArguments() {
        val summary = TurnFileChanges.summarize(listOf(tool("1", "write_file", input = """{"path":"/w/notes.txt","content":"a\nb\nc"}""")))!!
        assertEquals("/w/notes.txt", summary.files.single().path)
        assertEquals(3, summary.files.single().added)
        assertNull(TurnFileChanges.summarize(listOf(tool("1", "read_file", input = """{"path":"x"}"""))))
    }

    @Test
    fun renamesAndDeletes() {
        val changes = TurnFileChanges.diffChanges("diff --git a/x b/y\nrename from x\nrename to y\ndiff --git a/z b/z\n--- a/z\n+++ /dev/null\n@@ -1 +0,0 @@\n-gone\n", "t")
        assertEquals(TurnFileChanges.Action.Renamed, changes[0].action)
        assertEquals("y", changes[0].path)
        assertEquals("x", changes[0].from)
        assertEquals(TurnFileChanges.Action.Deleted, changes[1].action)
    }

    @Test
    fun longLines() {
        TurnFileChanges.diffChanges("--- a/" + "x".repeat(50_000) + "\n+++ b/y\n@@ -1 +1 @@\n-" + "a".repeat(50_000) + "\n+b\n", "t")
        TurnFileChanges.diffChanges("@@ " + "-".repeat(50_000), "t")
    }
}

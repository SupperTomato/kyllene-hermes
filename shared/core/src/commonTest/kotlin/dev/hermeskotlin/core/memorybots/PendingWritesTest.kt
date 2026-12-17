package dev.hermeskotlin.core.memorybots

import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class PendingWritesTest {

    private val memoryListing = """
        Pending memory writes (3):
          a1b2c3d4  add to memory: Prefers metric units
          e5f6a7b8 [auto]  background review consolidation (replace on memory): replace: old text
              replaces entry: Lives near the old station, takes the 8:10 train
          0c0c0c0c  replace in user profile: entry matching: likes tea
        whole entry becomes: likes green tea
              replaces entry: likes tea with milk

        Apply: /memory approve <id>   Reject: /memory reject <id>
    """.trimIndent()

    @Test
    fun readsEachStagedMemoryWriteWithItsKindOriginAndTexts() {
        val listing = PendingWritesParser.parse(PendingSubsystem.Memory, memoryListing)
        assertEquals(listOf("a1b2c3d4", "e5f6a7b8", "0c0c0c0c"), listing.items.map { it.id })
        val add = listing.items[0]
        assertEquals(PendingWriteKind.Add, add.kind)
        assertEquals(PendingOrigin.Chat, add.origin)
        assertEquals("memory", add.target)
        assertEquals("Prefers metric units", add.newText)
        val review = listing.items[1]
        assertEquals(PendingWriteKind.Replace, review.kind)
        assertEquals(PendingOrigin.Background, review.origin)
        assertEquals("Lives near the old station, takes the 8:10 train", review.oldText)
        val replace = listing.items[2]
        assertEquals("user profile", replace.target)
        assertEquals("likes tea with milk", replace.oldText)
        assertEquals("likes green tea", replace.newText)
    }

    @Test
    fun readsSkillWritesAndTheGateBeingOff() {
        val skills = PendingWritesParser.parse(
            PendingSubsystem.Skills,
            """
            Pending skills writes (2):
              11112222  create 'trip-planner' — Plans trips (812 chars)
              33334444 [auto]  delete skill 'old-notes'

            Apply: /skills approve <id>   Reject: /skills reject <id>
            Review full diff: /skills diff <id>
            """.trimIndent(),
        )
        assertEquals(PendingWriteKind.Skill, skills.items[0].kind)
        assertEquals("trip-planner", skills.items[0].target)
        assertEquals(PendingWriteKind.Remove, skills.items[1].kind)
        assertEquals(PendingOrigin.Background, skills.items[1].origin)

        val off = PendingWritesParser.parse(PendingSubsystem.Skills, "Skill write approval is off (skills.write_approval). Enable it with /skills approval on.")
        assertTrue(off.gateOff)
        assertTrue(off.items.isEmpty())
        assertTrue(PendingWritesParser.parse(PendingSubsystem.Memory, "No pending memory writes.").items.isEmpty())
        assertTrue(PendingWritesParser.parse(PendingSubsystem.Memory, null).unsupported)
    }

    @Test
    fun readsWhatApprovingSaid() {
        val ok = PendingWritesParser.outcome("Approved 2 memory write(s).\nOverwrote entire entry (re-add anything you still need):\n  a1: old")
        assertTrue(ok.ok)
        val failed = PendingWritesParser.outcome("Approved 0 memory write(s).\nFailed:\n  a1: memory store unavailable")
        assertFalse(failed.ok)
        assertEquals(listOf("a1: memory store unavailable"), failed.failed)
        assertTrue(PendingWritesParser.outcome("No pending memory write with id 'zz'.").notFound)
    }

    @Test
    fun runsTheGatewaysOwnCommandsForTheProfile() = runTest {
        val calls = mutableListOf<Triple<String?, String, String>>()
        val api = PendingWritesApi { profile, name, arg ->
            calls += Triple(profile, name, arg)
            if (arg == "pending") "No pending $name writes." else "Approved 1 $name write(s)."
        }
        val all = api.listAll("work")
        assertEquals(2, all.size)
        assertTrue(api.approve("work", PendingSubsystem.Skills, "all").ok)
        api.reject(null, PendingSubsystem.Memory, "a1")
        assertEquals(
            listOf(Triple("work", "memory", "pending"), Triple("work", "skills", "pending"), Triple("work", "skills", "approve all"), Triple(null, "memory", "reject a1")),
            calls,
        )
        assertNull(PendingWritesApi { _, _, _ -> null }.skillDiff(null, "x"))
    }
}

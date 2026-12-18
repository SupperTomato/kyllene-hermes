package dev.hermeskotlin.core.push4

import dev.hermeskotlin.core.notify3.Notify3InboxItem
import dev.hermeskotlin.core.notify3.Notify3InboxPage
import dev.hermeskotlin.core.rpc.RpcException
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertTrue

class Push4ProfileInboxTest {

    private fun item(session: String, job: String, at: Double, unread: Boolean = true) =
        Notify3InboxItem(session, job, job.uppercase(), at, "Report $job", unread, running = false)

    @Test
    fun everyRosterProfileIsReadAndMergedNewestFirstUnderItsOwnBot() = runTest {
        val asked = mutableListOf<String?>()
        val inbox = Push4ProfileInbox(
            list = { _, profile ->
                asked += profile
                when (profile) {
                    "default" -> Notify3InboxPage(listOf(item("s1", "brief", 100.0)), 1)
                    "work" -> Notify3InboxPage(listOf(item("s2", "digest", 300.0, unread = false), item("s3", "brief", 50.0)), 1)
                    else -> error("not in the roster")
                }
            },
            roster = { listOf("default", "work") },
        )
        val read = inbox.read(100)!!
        assertEquals(listOf<String?>("default", "work"), asked.sortedBy { it })
        assertEquals(listOf("work/digest", "default/brief", "work/brief"), read.runs.map { "${it.run.bot}/${it.run.job}" })
        assertEquals(listOf("work", "default", "work"), read.runs.map { it.profile })
        assertEquals(emptyMap(), read.errors)
    }

    @Test
    fun oneProfileOrNoRosterReadsTheInboxAsBeforeWithoutNamingAProfile() = runTest {
        val asked = mutableListOf<String?>()
        val list: suspend (Int, String?) -> Notify3InboxPage? = { _, profile ->
            asked += profile
            Notify3InboxPage(listOf(item("s1", "brief", 10.0)), 1)
        }
        val none = Push4ProfileInbox(list, roster = { null }).read(50)!!
        assertEquals("default", none.runs.single().run.bot)
        val one = Push4ProfileInbox(list, roster = { listOf("solo") }).read(50)!!
        assertEquals("solo", one.runs.single().run.bot)
        assertNull(one.runs.single().profile)
        assertEquals(listOf<String?>(null, null), asked)
    }

    @Test
    fun aFailingProfileShowsItsOwnErrorWhileTheOthersList() = runTest {
        val inbox = Push4ProfileInbox(
            list = { _, profile ->
                if (profile == "broken") throw RpcException(4003, "profile store locked")
                Notify3InboxPage(listOf(item("s-$profile", "job", 1.0)), 1)
            },
            roster = { listOf("default", "broken", "work") },
        )
        val read = inbox.read(100)!!
        assertEquals(setOf("default", "work"), read.runs.map { it.run.bot }.toSet())
        assertEquals(mapOf("broken" to "profile store locked"), read.errors)
    }

    @Test
    fun everyProfileFailingIsAFailureAndAGatewayWithoutTheInboxIsNull() = runTest {
        assertFailsWith<RpcException> {
            Push4ProfileInbox({ _, _ -> throw RpcException(0, "down") }, roster = { listOf("a", "b") }).read(10)
        }
        assertNull(Push4ProfileInbox({ _, _ -> null }, roster = { listOf("a", "b") }).read(10))
    }

    @Test
    fun neverReadsMoreProfilesThanTheRosterHasNorBadNames() = runTest {
        val asked = mutableListOf<String?>()
        val roster = (1..40).map { "p$it" } + listOf("bad name", "p1")
        Push4ProfileInbox({ _, profile -> asked += profile; Notify3InboxPage(emptyList(), 0) }, roster = { roster }).read(10)
        assertEquals(Push4ProfileInbox.MAX_PROFILES, asked.size)
        assertTrue(asked.none { it == "bad name" })
        assertEquals(asked.size, asked.toSet().size)
    }
}

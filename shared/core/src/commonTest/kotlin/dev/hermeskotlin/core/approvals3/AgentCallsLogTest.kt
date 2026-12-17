package dev.hermeskotlin.core.approvals3

import dev.hermeskotlin.core.chat.ApprovalChoice
import dev.hermeskotlin.core.settings.Approvals3Confirm
import dev.hermeskotlin.core.storage.InMemoryKeyValueStore
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class AgentCallsLogTest {
    @Test
    fun callsAreKeptNewestFirstAndOutliveARestart() = runTest {
        val store = InMemoryKeyValueStore()
        val log = AgentCallsLog(store) { 10L }
        log.record(AgentCallLogEntry("c1", 0, "Build bot", "Tests failed", AgentCallLogOutcome.Missed, chatId = "s1"))
        log.record(AgentCallLogEntry("c2", 20, "Trip", "Train booked", AgentCallLogOutcome.Answered))
        assertEquals(listOf("c2", "c1"), log.entries.value.map { it.id })
        assertEquals(10L, log.entries.value.last().at)
        val again = AgentCallsLog(store)
        again.load()
        assertEquals(listOf("c2", "c1"), again.entries.value.map { it.id })
        repeat(AgentCallsLog.MAX + 5) { log.record(AgentCallLogEntry("n$it", 1, "x", "y", AgentCallLogOutcome.Declined)) }
        assertEquals(AgentCallsLog.MAX, log.entries.value.size)
    }

    @Test
    fun aDeclineNoteIsOneShortLine() {
        assertEquals("On a train", AgentCallDeclineNote.check("  On a\n train "))
        assertNull(AgentCallDeclineNote.check("   "))
        assertNull(AgentCallDeclineNote.check("x".repeat(AgentCallDeclineNote.MAX + 1)))
        assertEquals("x".repeat(60), AgentCallDeclineNote.check("x".repeat(60)))
        assertEquals(listOf("busy", "outside", "text"), AgentCallDeclineNote.QUICK.keys.toList())
    }

    @Test
    fun aMissedCallShowsAShortReason() {
        assertEquals("Tests failed", AgentCallMissed.preview("Tests   failed"))
        val long = AgentCallMissed.preview("a".repeat(100))
        assertEquals(AgentCallMissed.PREVIEW, long.length)
        assertTrue(long.endsWith("…"))
    }

    @Test
    fun ringMeIsOfferedOnlyAfterACallThatEndedWell() {
        assertTrue(AgentCallRingMe.canAsk(connected = true, endedNormally = true, agentCanRing = true, hasChat = true))
        assertFalse(AgentCallRingMe.canAsk(connected = false, endedNormally = true, agentCanRing = true, hasChat = true))
        assertFalse(AgentCallRingMe.canAsk(connected = true, endedNormally = false, agentCanRing = true, hasChat = true))
        assertFalse(AgentCallRingMe.canAsk(connected = true, endedNormally = true, agentCanRing = false, hasChat = true))
    }

    @Test
    fun aBotsOwnRingtoneWinsOverTheOneForAll() {
        val perBot = mapOf("trip" to "content://tones/trip")
        assertEquals("content://tones/trip", AgentCallRingtones.toneFor("trip", perBot, "content://tones/all"))
        assertEquals("content://tones/all", AgentCallRingtones.toneFor("other", perBot, "content://tones/all"))
        assertNull(AgentCallRingtones.toneFor(null, perBot, null))
        assertNull(AgentCallRingtones.channelId(null))
        assertNotEquals(AgentCallRingtones.channelId("a"), AgentCallRingtones.channelId("b"))
    }

    @Test
    fun denyNeverAsksForTheFingerprint() {
        for (mode in Approvals3Confirm.entries) assertFalse(Approvals3ConfirmPolicy.needs(mode, ApprovalChoice.Deny, "s", emptySet()))
        assertFalse(Approvals3ConfirmPolicy.needs(Approvals3Confirm.Off, ApprovalChoice.Once, "s", emptySet()))
        assertTrue(Approvals3ConfirmPolicy.needs(Approvals3Confirm.EveryAllow, ApprovalChoice.Once, "s", setOf("s")))
        assertTrue(Approvals3ConfirmPolicy.needs(Approvals3Confirm.FirstInChat, ApprovalChoice.Session, "s", emptySet()))
        assertFalse(Approvals3ConfirmPolicy.needs(Approvals3Confirm.FirstInChat, ApprovalChoice.Once, "s", setOf("s")))
        assertTrue(Approvals3ConfirmPolicy.needsForApprovalsOff(Approvals3Confirm.FirstInChat))
        assertFalse(Approvals3ConfirmPolicy.needsForApprovalsOff(Approvals3Confirm.Off))
    }
}

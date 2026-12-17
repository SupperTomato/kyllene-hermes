package dev.hermeskotlin.core.approvals3

import dev.hermeskotlin.core.storage.InMemoryKeyValueStore
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class EmergencyStopTest {
    private class FakeGateway(var up: Boolean = true) : EmergencyStopGateway {
        val calls = mutableListOf<String>()
        var seenEngagedFirst: Boolean? = null
        var stop: EmergencyStop? = null
        override fun reachable() = up
        override suspend fun interruptRunning(): Pair<Int, List<String>> {
            calls += "interrupt"
            // The phone was already refusing phone actions when the gateway was told.
            seenEngagedFirst = stop?.blocksPhoneActions
            return 2 to listOf("Stuck chat")
        }
        override suspend fun pauseJobs(): Pair<List<EmergencyStopPausedJob>, List<String>> {
            calls += "pause"
            return listOf(EmergencyStopPausedJob("https://gw.test", null, "j1", "Digest")) to emptyList()
        }
        override suspend fun resumeJobs(jobs: List<EmergencyStopPausedJob>): Pair<Int, List<String>> {
            calls += "resume:" + jobs.joinToString { it.id }
            return jobs.size to emptyList()
        }
    }

    @Test
    fun engagingStopsPhoneActionsFirstThenTellsTheGateway() = runTest {
        val gateway = FakeGateway()
        var localStops = 0
        val stop = EmergencyStop(InMemoryKeyValueStore(), local = { listOf(EmergencyStopLocal { localStops++; 3 }) }, gateway = { gateway }, now = { 5L })
        gateway.stop = stop
        val report = stop.engage()
        assertTrue(stop.blocksPhoneActions)
        assertEquals(true, gateway.seenEngagedFirst)
        assertEquals(1, localStops)
        assertEquals(EmergencyStopReport(phoneActionsStopped = 3, turnsInterrupted = 2, jobsPaused = 1, failures = listOf("Stuck chat")), report)
        assertEquals(EmergencyStopLevel.Everything, stop.state.value.level)
        assertEquals(listOf("j1"), stop.state.value.pausedJobs.map { it.id })
        assertEquals(EmergencyStopAction.Engaged, stop.state.value.log.single().action)
        assertEquals(report, stop.state.value.lastReport)
    }

    @Test
    fun offlineItStillHoldsPhoneActionsAndSaysTheGatewayWasntReached() = runTest {
        val gateway = FakeGateway(up = false)
        val stop = EmergencyStop(InMemoryKeyValueStore(), local = { emptyList() }, gateway = { gateway })
        val report = stop.engage()
        assertTrue(stop.blocksPhoneActions)
        assertTrue(report.gatewayUnreached)
        assertTrue(gateway.calls.isEmpty())
        // Pressed again once back online: the gateway's part is done then.
        gateway.up = true
        val again = stop.engage()
        assertFalse(again.gatewayUnreached)
        assertEquals(listOf("interrupt", "pause"), gateway.calls)
        assertEquals(EmergencyStopAction.GatewayRetried, stop.state.value.log.last().action)
    }

    @Test
    fun phoneActionsOnlyLeavesTheGatewayAloneAndRaisingAddsIt() = runTest {
        val gateway = FakeGateway()
        val stop = EmergencyStop(InMemoryKeyValueStore(), local = { emptyList() }, gateway = { gateway })
        stop.engage(EmergencyStopLevel.PhoneActions)
        assertTrue(gateway.calls.isEmpty())
        assertEquals(EmergencyStopLevel.PhoneActions, stop.state.value.level)
        // Off is never a level to engage at: it floors at phone actions.
        stop.engage(EmergencyStopLevel.Off)
        assertEquals(EmergencyStopLevel.PhoneActions, stop.state.value.level)
        stop.engage(EmergencyStopLevel.Everything)
        assertEquals(EmergencyStopLevel.Everything, stop.state.value.level)
        assertEquals(EmergencyStopAction.Raised, stop.state.value.log.last().action)
        // A lower level doesn't lower it: only Resume does.
        stop.engage(EmergencyStopLevel.PhoneActions)
        assertEquals(EmergencyStopLevel.Everything, stop.state.value.level)
    }

    @Test
    fun itOutlivesARestartAndResumeStartsOnlyTheRoutinesItPaused() = runTest {
        val store = InMemoryKeyValueStore()
        val gateway = FakeGateway()
        EmergencyStop(store, local = { emptyList() }, gateway = { gateway }).engage()
        val restarted = EmergencyStop(store, local = { emptyList() }, gateway = { gateway })
        restarted.load()
        assertTrue(restarted.blocksPhoneActions)
        val report = restarted.resume()
        assertFalse(restarted.blocksPhoneActions)
        assertEquals(1, report.jobsResumed)
        assertEquals("resume:j1", gateway.calls.last())
        assertTrue(restarted.state.value.pausedJobs.isEmpty())
        assertEquals(EmergencyStopAction.Resumed, restarted.state.value.log.last().action)
    }

    @Test
    fun routinesItCouldntResumeStayListed() = runTest {
        val gateway = FakeGateway()
        val stop = EmergencyStop(InMemoryKeyValueStore(), local = { emptyList() }, gateway = { gateway })
        stop.engage()
        gateway.up = false
        val report = stop.resume()
        assertTrue(report.gatewayUnreached)
        assertFalse(stop.blocksPhoneActions)
        assertEquals(listOf("j1"), stop.state.value.pausedJobs.map { it.id })
    }
}

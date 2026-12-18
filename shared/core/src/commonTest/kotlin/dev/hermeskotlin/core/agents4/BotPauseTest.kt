package dev.hermeskotlin.core.agents4

import dev.hermeskotlin.core.storage.InMemoryKeyValueStore
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class BotPauseTest {

    private class FakeGateway(var url: String? = "https://gw.fixture.example") : BotPauseGateway {
        val turns = mutableListOf(BotRunningTurn(listOf("s1", "r1"), "Morning digest"))
        val routines = linkedMapOf(
            "j1" to Triple(BotPausedRoutine("j1", "ops", "Check the backups"), true, false),
            "j2" to Triple(BotPausedRoutine("j2", "ops", "Weekly report"), true, false),
        )
        val stopped = mutableListOf<BotRunningTurn>()
        val refuse = mutableSetOf<String>()
        var pauseCalls = 0

        override fun gateway(): String? = url
        override suspend fun runningTurns(bot: String, chatIds: Set<String>) = turns.toList()
        override suspend fun stop(turn: BotRunningTurn): Boolean {
            stopped += turn
            return true
        }
        override suspend fun enabledRoutines(bot: String) = routines.values.filter { it.second && !it.third }.map { it.first }
        override suspend fun pausedRoutineIds(bot: String) = routines.filterValues { it.third }.keys.toSet()
        override suspend fun pauseRoutine(routine: BotPausedRoutine): Boolean {
            pauseCalls++
            if (routine.id in refuse) return false
            routines[routine.id] = routines.getValue(routine.id).copy(third = true)
            return true
        }
        override suspend fun resumeRoutine(routine: BotPausedRoutine): Boolean {
            if (routine.id in refuse) return false
            routines[routine.id] = routines.getValue(routine.id).copy(third = false)
            return true
        }
    }

    @Test
    fun pauseStopsTurnsSwitchesOffRoutinesAndRemembersThem() = runTest {
        val gateway = FakeGateway()
        val store = InMemoryKeyValueStore()
        val pause = BotPause(store, { gateway }, now = { 1000L })

        val plan = pause.plan("ops")
        assertEquals(listOf("Morning digest"), plan.turns.map { it.title })
        assertEquals(listOf("j1", "j2"), plan.routines.map { it.id })

        val report = pause.pause("ops", plan)
        assertEquals(1, report.turnsStopped)
        assertEquals(2, report.routinesPaused)
        assertTrue(report.failed.isEmpty())
        val record = pause.recordOf("Ops")!!
        assertEquals(listOf("j1", "j2"), record.routines.map { it.id })
        assertTrue(record.pending.isEmpty())

        // A fresh BotPause reads the same record back from the device.
        val again = BotPause(store, { gateway })
        again.load()
        assertEquals(listOf("j1", "j2"), again.recordOf("ops")!!.routines.map { it.id })
    }

    @Test
    fun resumePutsBackExactlyThePausedRoutinesNotOnesPausedBefore() = runTest {
        val gateway = FakeGateway()
        // A routine the user had paused by hand before: it isn't in the plan, so Resume leaves it paused.
        gateway.routines["j3"] = Triple(BotPausedRoutine("j3", "ops", "Old one"), true, true)
        val pause = BotPause(InMemoryKeyValueStore(), { gateway })
        pause.pause("ops", pause.plan("ops"))

        val report = pause.resume("ops")

        assertEquals(2, report.routinesResumed)
        assertEquals(false, gateway.routines.getValue("j1").third)
        assertEquals(false, gateway.routines.getValue("j2").third)
        assertEquals(true, gateway.routines.getValue("j3").third)
        assertNull(pause.recordOf("ops"))
    }

    @Test
    fun resumeSkipsARoutineSwitchedBackOnByHand() = runTest {
        val gateway = FakeGateway()
        val pause = BotPause(InMemoryKeyValueStore(), { gateway })
        pause.pause("ops", pause.plan("ops"))
        gateway.routines["j1"] = gateway.routines.getValue("j1").copy(third = false)

        assertEquals(1, pause.resume("ops").routinesResumed)
    }

    @Test
    fun aRefusedRoutineIsReportedAndKeptForTheNextResume() = runTest {
        val gateway = FakeGateway()
        val pause = BotPause(InMemoryKeyValueStore(), { gateway })
        pause.pause("ops", pause.plan("ops"))
        gateway.refuse += "j2"

        val report = pause.resume("ops")

        assertEquals(1, report.routinesResumed)
        assertEquals(listOf("Weekly report"), report.failed)
        assertEquals(listOf("j2"), pause.recordOf("ops")!!.routines.map { it.id })
        gateway.refuse.clear()
        assertEquals(1, pause.resume("ops").routinesResumed)
        assertNull(pause.recordOf("ops"))
    }

    @Test
    fun aPauseCutShortIsFinishedLater() = runTest {
        val gateway = FakeGateway()
        val store = InMemoryKeyValueStore()
        // As if the app had died after writing the plan, before switching anything off.
        val half = BotPauseRecord(
            gateway = "https://gw.fixture.example",
            bot = "ops",
            routines = emptyList(),
            pending = gateway.routines.values.map { it.first },
        )
        store.put(BotPause.KEY, dev.hermeskotlin.core.network.HermesJson.encodeToString(kotlinx.serialization.builtins.ListSerializer(BotPauseRecord.serializer()), listOf(half)))
        val pause = BotPause(store, { gateway })

        val report = pause.finishInterrupted("ops")!!

        assertEquals(2, report.routinesPaused)
        assertTrue(pause.recordOf("ops")!!.pending.isEmpty())
        assertEquals(2, pause.recordOf("ops")!!.routines.size)
        assertNull(pause.finishInterrupted("ops"))
    }

    @Test
    fun notConnectedPausesNothing() = runTest {
        val gateway = FakeGateway(url = null)
        val pause = BotPause(InMemoryKeyValueStore(), { gateway })

        assertTrue(pause.plan("ops").unreachable)
        assertTrue(pause.pause("ops", BotPausePlan(emptyList(), emptyList())).unreachable)
        assertEquals(0, gateway.pauseCalls)
    }

    @Test
    fun aPauseOnOneGatewayIsntAPauseOnAnother() = runTest {
        val gateway = FakeGateway()
        val pause = BotPause(InMemoryKeyValueStore(), { gateway })
        pause.pause("ops", pause.plan("ops"))
        gateway.url = "https://other.fixture.example"

        assertNull(pause.recordOf("ops"))
    }
}

package dev.hermeskotlin.core.diagnostics

import dev.hermeskotlin.core.storage.InMemoryKeyValueStore
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class Ops4TimingLogTest {
    @AfterTest
    fun unhook() {
        Ops4Timing.listener = null
    }

    @Test
    fun aConnectIsOneLineOfTimingsWithTheTimeAway() = runTest {
        val log = Ops4TimingLog(InMemoryKeyValueStore(), backgroundScope, clock = { 0 })
        fun step(s: Ops4Step, at: Long) = log.on(Ops4TimingEvent.Step(s), at, null)
        step(Ops4Step.Paused, 1_000)
        step(Ops4Step.Resumed, 313_000)
        step(Ops4Step.ConnectStart, 313_100)
        step(Ops4Step.Ticket, 313_512)
        step(Ops4Step.Socket, 314_202)
        step(Ops4Step.Ready, 314_322)
        val lines = log.entries.first { it.size == 2 }.map { it.text }
        assertEquals("app in the background: connection paused", lines[0])
        assertEquals("connect: ticket 412 ms, socket 690 ms, ready 120 ms, total 1222 ms (back after 312 s away)", lines[1])
    }

    @Test
    fun failuresRenewalsOpensSendsAndTheFirstReplyText() = runTest {
        val log = Ops4TimingLog(InMemoryKeyValueStore(), backgroundScope, clock = { 0 })
        log.on(Ops4TimingEvent.Step(Ops4Step.ConnectStart), 0, null)
        log.on(Ops4TimingEvent.Step(Ops4Step.Ticket), 100, null)
        log.on(Ops4TimingEvent.Step(Ops4Step.Lost), 5_100, null)
        log.on(Ops4TimingEvent.Step(Ops4Step.RenewStart), 6_000, null)
        log.on(Ops4TimingEvent.Step(Ops4Step.Renewed), 6_250, null)
        log.on(Ops4TimingEvent.Request("session.resume"), 7_000, 340)
        log.on(Ops4TimingEvent.Request("prompt.submit"), 8_000, 80)
        log.on(Ops4TimingEvent.FirstText, 9_920, null)
        // Only the first text after a send counts.
        log.on(Ops4TimingEvent.FirstText, 9_990, null)
        log.on(Ops4TimingEvent.Request("config.get"), 10_000, 5)
        val lines = log.entries.first { it.size == 5 }.map { it.text }
        assertEquals(
            listOf(
                "connect failed after 5100 ms (opening the socket)",
                "sign-in renewed in 250 ms",
                "chat opened: history in 340 ms",
                "send: accepted in 80 ms",
                "reply: first text 2000 ms after the send",
            ),
            lines,
        )
    }

    @Test
    fun cappedInSizeAndAgeAndKeptAcrossARestart() = runTest {
        var now = 10_000_000L
        val kv = InMemoryKeyValueStore()
        val log = Ops4TimingLog(kv, backgroundScope, clock = { now }, maxEntries = 3, maxAgeMillis = 1_000)
        repeat(5) { log.markSlowMoment(connected = it % 2 == 0) }
        assertEquals(3, log.entries.value.size)
        testScheduler.runCurrent()
        val again = Ops4TimingLog(kv, backgroundScope, clock = { now })
        again.load()
        assertEquals(3, again.entries.value.size)
        now += 2_000
        log.markSlowMoment(connected = false)
        assertEquals(1, log.entries.value.size)
        log.clear()
        assertTrue(log.entries.value.isEmpty())
    }

    @Test
    fun theHooksCostNothingWhileOffAndTimeOnlyTheChosenRequests() {
        assertEquals(7, Ops4Timing.timed("prompt.submit") { 7 })
        val heard = mutableListOf<Ops4TimingEvent>()
        Ops4Timing.listener = Ops4TimingListener { event, _, _ -> heard += event }
        Ops4Timing.timed("session.resume") { }
        Ops4Timing.timed("config.get") { }
        Ops4Timing.event("message.delta")
        Ops4Timing.event("tool.start")
        Ops4Timing.mark(Ops4Step.Ready)
        assertEquals(listOf(Ops4TimingEvent.Request("session.resume"), Ops4TimingEvent.FirstText, Ops4TimingEvent.Step(Ops4Step.Ready)), heard)
    }

    @Test
    fun theExportHoldsNoAddressOrKey() = runTest {
        val log = Ops4TimingLog(InMemoryKeyValueStore(), backgroundScope, clock = { 0 })
        log.markSlowMoment(connected = true)
        val text = log.exportText()
        assertTrue("slow moment" in text)
        assertFalse("://" in text)
    }
}

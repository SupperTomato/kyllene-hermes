package dev.hermeskotlin.core.ops4

import dev.hermeskotlin.core.admin.GevHostApi
import dev.hermeskotlin.core.gateway.GatewayRepository
import dev.hermeskotlin.core.gateway.SavedGateway
import dev.hermeskotlin.core.network.createHttpClient
import dev.hermeskotlin.core.settings.SettingsStore
import dev.hermeskotlin.core.storage.InMemoryKeyValueStore
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class Ops4HostAlertsTest {
    private val gw = "https://gateway.fixture.example"
    private val min = Ops4HostAlertRules.MINUTE
    private val on = Ops4DeviceSettings(hostAlerts = true, hostAlertGateways = listOf(gw))

    private fun reading(cpu: Double? = 10.0, memory: Double? = 10.0, disk: Double? = 10.0, reachable: Boolean = true) =
        Ops4HostReading(cpu, memory, disk, reachable)

    @Test
    fun anAlertOpensAfterItsMinutesOverAndClosesAfterItsMinutesUnder() {
        var state = Ops4HostAlertState()
        fun look(at: Long, r: Ops4HostReading): List<Ops4HostChange> {
            val (next, changes) = Ops4HostAlertRules.evaluate(on, gw, r, state, at)
            state = next
            return changes
        }
        // Memory: over 90% for 15 minutes, cleared after 15 under.
        assertEquals(emptyList(), look(0, reading(memory = 95.0)))
        assertEquals(emptyList(), look(14 * min, reading(memory = 96.0)))
        assertEquals(listOf(Ops4HostChange.Raised(gw, Ops4HostMetric.Memory, 97.0)), look(15 * min, reading(memory = 97.0)))
        assertEquals(1, state.open.size)
        // A dip under that doesn't last keeps it open; then 15 minutes under clears it.
        assertEquals(emptyList(), look(20 * min, reading(memory = 50.0)))
        assertEquals(emptyList(), look(25 * min, reading(memory = 95.0)))
        assertEquals(emptyList(), look(30 * min, reading(memory = 40.0)))
        assertEquals(listOf(Ops4HostChange.Cleared(gw, Ops4HostMetric.Memory)), look(45 * min, reading(memory = 40.0)))
        assertTrue(state.open.isEmpty())
        // Disk alerts at once (0 minutes).
        assertEquals(listOf(Ops4HostChange.Raised(gw, Ops4HostMetric.Disk, 93.0)), look(50 * min, reading(disk = 93.0)))
    }

    @Test
    fun anUnreachableGatewayAlertsOnlyForThatAndLeavesTheOtherRulesAlone() {
        var state = Ops4HostAlertState()
        val (s1, c1) = Ops4HostAlertRules.evaluate(on, gw, reading(cpu = 99.0), state, 0)
        state = s1
        assertEquals(emptyList(), c1)
        val (s2, c2) = Ops4HostAlertRules.evaluate(on, gw, reading(null, null, null, reachable = false), state, 30 * min)
        state = s2
        // Unreachable opens after its 30 minutes; the CPU rule's clock isn't advanced by a look that said nothing.
        assertEquals(emptyList(), c2)
        val (s3, c3) = Ops4HostAlertRules.evaluate(on, gw, reading(null, null, null, reachable = false), state, 61 * min)
        assertEquals(listOf<Ops4HostChange>(Ops4HostChange.Raised(gw, Ops4HostMetric.Unreachable, null)), c3)
        assertEquals(listOf(Ops4HostMetric.Unreachable), s3.open.map { it.metric })
    }

    @Test
    fun aRuleSwitchedOffOrAGatewayUnpickedClosesItsAlerts() {
        val (open, _) = Ops4HostAlertRules.evaluate(on, gw, reading(disk = 99.0), Ops4HostAlertState(), 0)
        assertEquals(1, open.open.size)
        val (_, off) = Ops4HostAlertRules.evaluate(on.copy(hostDisk = on.hostDisk.copy(on = false)), gw, reading(disk = 99.0), open, min)
        assertEquals(listOf<Ops4HostChange>(Ops4HostChange.Cleared(gw, Ops4HostMetric.Disk)), off)
        val (gone, _) = Ops4HostAlertRules.evaluate(on.copy(hostAlertGateways = emptyList()), gw, reading(disk = 99.0), open, min)
        assertTrue(gone.tracks.isEmpty())
    }

    @Test
    fun notifiedOnceThenAgainOnlyAfterASnoozeEndsNeverOnceAcknowledged() {
        val open = Ops4HostTrack(active = true, raisedAt = 0)
        assertTrue(Ops4HostAlertRules.shouldNotify(open, 0))
        val told = open.copy(notifiedAt = 0)
        assertFalse(Ops4HostAlertRules.shouldNotify(told, 10 * min))
        val snoozed = told.copy(snoozedUntil = 60 * min)
        assertFalse(Ops4HostAlertRules.shouldNotify(snoozed, 30 * min))
        assertTrue(Ops4HostAlertRules.shouldNotify(snoozed, 61 * min))
        assertFalse(Ops4HostAlertRules.shouldNotify(snoozed.copy(notifiedAt = 61 * min), 75 * min))
        assertFalse(Ops4HostAlertRules.shouldNotify(open.copy(acknowledged = true), 0))
    }

    @Test
    fun acknowledgeSnoozeAndUndoAreKept() = runTest {
        val kv = InMemoryKeyValueStore()
        val store = Ops4HostAlertStore(kv)
        store.edit { Ops4HostAlertRules.evaluate(on, gw, reading(disk = 99.0), it, 0).first }
        store.acknowledge(gw, Ops4HostMetric.Disk)
        assertTrue(Ops4HostAlertStore(kv).read().open.single().track.acknowledged)
        store.undo(gw, Ops4HostMetric.Disk)
        assertFalse(store.read().open.single().track.acknowledged)
        store.snooze(gw, Ops4HostMetric.Disk, 99)
        assertEquals(99L, store.state.value.open.single().track.snoozedUntil)
        // Nothing to acknowledge on a rule with no open alert.
        store.acknowledge(gw, Ops4HostMetric.Cpu)
        assertEquals(1, store.read().tracks.size)
    }

    @Test
    fun aRoundReadsOnlyThePickedGatewaysAndNotifiesOnce() = runTest {
        val asked = mutableListOf<String>()
        val api = GevHostApi(createHttpClient(MockEngine { request ->
            asked += request.url.host
            respond("""{"cpu_percent":12.0,"memory":{"total":100,"used":95,"percent":95.0},"disk":{"total":100,"used":10,"percent":10.0}}""",
                HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "application/json"))
        }))
        val gateways = GatewayRepository(InMemoryKeyValueStore()).apply {
            save(SavedGateway(gw))
            save(SavedGateway("https://other.fixture.example"))
        }
        val settings = SettingsStore(InMemoryKeyValueStore(), backgroundScope)
        settings.settings.first { it != null }
        var now = 0L
        val store = Ops4HostAlertStore(InMemoryKeyValueStore())
        val checker = Ops4HostChecker(api, gateways, settings, store, clock = { now })
        val raised = mutableListOf<Ops4HostMetric>()
        val notifier = object : Ops4HostNotifier {
            override fun raise(alert: Ops4HostAlert, label: String): Boolean { raised += alert.metric; return true }
            override fun clear(gateway: String, metric: Ops4HostMetric) = Unit
        }
        // The checker's read timeout runs on real time: under runTest's virtual clock it fires before an engine that
        // answers on another thread (the Android host tests') has replied.
        withContext(Dispatchers.Default) {
            // Off: nothing is read.
            checker.checkAll(notifier)
            assertTrue(asked.isEmpty())
            settings.update { it.copy(ops4Device = on) }
            settings.settings.first { it?.ops4Device?.hostAlerts == true }
            checker.checkAll(notifier)
            now = 15 * min
            checker.checkAll(notifier)
            now = 30 * min
            checker.checkAll(notifier)
        }
        assertEquals(listOf("gateway.fixture.example"), asked.distinct())
        assertEquals(listOf(Ops4HostMetric.Memory), raised)
    }
}

package dev.hermeskotlin.core.reach

import dev.hermeskotlin.core.rpc.FakeTransport
import dev.hermeskotlin.core.rpc.JsonRpcClient
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonPrimitive
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class ReachRoundTripTest {

    @Test
    fun aPingAnsweredIsARoundTripAndOtherRepliesAreNot() {
        var now = 1_000L
        val trip = ReachRoundTrip { now }
        assertNull(trip.millis.value)
        trip.sent("ping1")
        now += 42
        trip.answered("c7")
        assertNull(trip.millis.value)
        trip.answered("ping1")
        assertEquals(42L, trip.millis.value)
        // A late duplicate doesn't count twice.
        now += 500
        trip.answered("ping1")
        assertEquals(42L, trip.millis.value)
    }

    @Test
    fun labelsReadInMillisecondsThenSeconds() {
        assertEquals("42 ms", reachRoundTripLabel(42))
        assertEquals("999 ms", reachRoundTripLabel(999))
        assertEquals("1.2 s", reachRoundTripLabel(1_250))
    }

    @Test
    fun theHeartbeatsPingIsTimed() = runTest {
        val transport = FakeTransport()
        val client = JsonRpcClient(transport, clock = { testScheduler.currentTime })
        val pump = launch { runCatching { client.run() } }
        transport.push(FakeTransport.READY)
        client.ready.await()
        // The first ping goes out after the 15 s interval; the gateway answers it 37 ms later.
        testScheduler.advanceTimeBy(15_000)
        testScheduler.runCurrent()
        val ping = transport.awaitSent { it["method"]?.jsonPrimitive?.contentOrNull == "gateway.ping" }
        val id = ping["id"]!!.jsonPrimitive.contentOrNull
        testScheduler.advanceTimeBy(37)
        transport.push("""{"jsonrpc":"2.0","id":"$id","result":{"ok":true}}""")
        testScheduler.runCurrent()
        assertEquals(37L, client.roundTrip.millis.value)
        pump.cancel()
    }
}

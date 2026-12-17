package dev.hermeskotlin.core.reach

import dev.hermeskotlin.core.network.createHttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.engine.mock.toByteArray
import io.ktor.http.HttpStatusCode
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ReachWakeTest {

    private val mac = "AA:bb:cc:dd:ee:01"

    @Test
    fun macAddressesParseInTheUsualSpellings() {
        val bytes = byteArrayOf(0xAA.toByte(), 0xBB.toByte(), 0xCC.toByte(), 0xDD.toByte(), 0xEE.toByte(), 0x01)
        for (text in listOf("aa:bb:cc:dd:ee:01", "AA-BB-CC-DD-EE-01", "aabb.ccdd.ee01", "aabbccddee01")) {
            assertContentEquals(bytes, reachParseMac(text), text)
        }
        assertNull(reachParseMac("aa:bb:cc:dd:ee"))
        assertNull(reachParseMac("zz:bb:cc:dd:ee:01"))
    }

    @Test
    fun theMagicPacketIsSixFfsThenTheAddressSixteenTimes() {
        val packet = reachMagicPacket(reachParseMac(mac)!!)
        assertEquals(102, packet.size)
        assertTrue(packet.take(6).all { it == 0xFF.toByte() })
        for (i in 0 until 16) assertContentEquals(reachParseMac(mac), packet.copyOfRange(6 + i * 6, 12 + i * 6))
    }

    @Test
    fun aWakeBroadcastsToTheLanUnlessTheLocalNetworkIsHeldBack() = runTest {
        val sent = mutableListOf<Triple<String, Int, Int>>()
        val udp: suspend (String, Int, ByteArray) -> Boolean = { host, port, bytes -> sent += Triple(host, port, bytes.size); true }
        val settings = ReachGatewaySettings(wakeMac = mac, wakeBroadcast = "192.168.1.255")
        assertEquals(ReachWakeResult.Sent, ReachWake({ null }, udp = udp).wake(settings))
        assertEquals(Triple("192.168.1.255", 9, 102), sent.first())

        val held = object : LocalNetworkAccess {
            override val enforced = true
            override fun granted() = false
            override suspend fun isLocal(host: String) = true
        }
        sent.clear()
        assertEquals(ReachWakeResult.LocalNetworkBlocked, ReachWake({ null }, held, udp).wake(settings))
        assertTrue(sent.isEmpty())
        assertEquals(ReachWakeResult.NoMac, ReachWake({ null }, udp = udp).wake(ReachGatewaySettings()))
    }

    @Test
    fun aHelperOnTheLanIsAskedInstead() = runTest {
        var body = ""
        val engine = MockEngine { request ->
            body = request.body.toByteArray().decodeToString()
            respond("", HttpStatusCode.OK)
        }
        val client = createHttpClient(engine)
        val settings = ReachGatewaySettings(wakeMac = mac, wakeHelperUrl = "http://100.64.0.9:8080/wake")
        val result = ReachWake({ client }, udp = { _, _, _ -> error("no broadcast with a helper") }).wake(settings)
        assertEquals(ReachWakeResult.Sent, result)
        assertTrue("\"mac\":\"$mac\"" in body)
    }
}

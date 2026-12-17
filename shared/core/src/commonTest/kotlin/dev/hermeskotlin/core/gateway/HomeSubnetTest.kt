package dev.hermeskotlin.core.gateway

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class HomeSubnetTest {

    private fun link(ip: String, prefix: Int) = HomeSubnet.Link(HomeSubnet.ipv4(ip)!!, prefix)

    @Test
    fun parsesOnlyIpv4Literals() {
        assertEquals(listOf<Byte>(192.toByte(), 168.toByte(), 1, 20), HomeSubnet.ipv4("192.168.1.20")!!.toList())
        assertNull(HomeSubnet.ipv4("hermes.lan"))
        assertNull(HomeSubnet.ipv4("1.2.3"))
        assertNull(HomeSubnet.ipv4("1.2.3.256"))
        assertNull(HomeSubnet.ipv4("1.2.3.-4"))
    }

    @Test
    fun anAddressOnTheWifisSubnetIsDirect() {
        val home = listOf(link("192.168.1.42", 24))
        assertTrue(HomeSubnet.contains(home, HomeSubnet.ipv4("192.168.1.5")!!))
        assertFalse(HomeSubnet.contains(home, HomeSubnet.ipv4("192.168.2.5")!!))
        assertFalse(HomeSubnet.contains(listOf(link("10.0.0.7", 24)), HomeSubnet.ipv4("192.168.1.5")!!))
    }

    @Test
    fun prefixesThatAreNotWholeBytes() {
        val net = listOf(link("172.16.5.1", 12))
        assertTrue(HomeSubnet.contains(net, HomeSubnet.ipv4("172.31.0.9")!!))
        assertFalse(HomeSubnet.contains(net, HomeSubnet.ipv4("172.32.0.9")!!))
    }

    @Test
    fun resolveSkipsAHomeIpOnAnotherNetworkButKeepsNamesAndUnknowns() {
        val gateway = SavedGateway(url = "https://box.example.ts.net", localUrl = "http://192.168.1.5:9119")
        fun endpoints(direct: Boolean?) = GatewayEndpoints(object : LocalNetwork {
            override fun onLocalNetwork() = true
            override fun reachesDirectly(host: String) = direct
        })
        assertEquals(gateway.localGatewayUrl, endpoints(true).resolve(gateway))
        assertEquals(gateway.gatewayUrl, endpoints(false).resolve(gateway))
        assertEquals(gateway.localGatewayUrl, endpoints(null).resolve(gateway))
    }
}

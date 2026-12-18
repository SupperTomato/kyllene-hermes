package dev.hermeskotlin.core.gateway

import dev.hermeskotlin.core.network.createHttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.engine.mock.respondError
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ConnectLinkTest {

    @Test
    fun aLinkGoesIntoAQrCodeAndComesBackWhole() {
        val link = ConnectLink("http://100.64.0.1:9119", localUrl = "http://192.168.1.5:9119", name = "Home & office", sessionToken = "a b+c/=")
        val uri = link.toUri()
        assertTrue(uri.startsWith("hermes://connect?"), uri)
        assertEquals(link, ConnectLink.parse(uri))
        assertEquals(ConnectLink("http://100.64.0.1:9119"), ConnectLink.parse(ConnectLink("http://100.64.0.1:9119").toUri()))
    }

    @Test
    fun theDesktopSchemeAndABareAddressCountToo() {
        assertEquals("http://100.64.0.1:9119", ConnectLink.parse("luna://connect?url=http%3A%2F%2F100.64.0.1%3A9119")?.url)
        // Setup links of the app's names before Luna, as old QR codes carry them.
        assertEquals("http://100.64.0.1:9119", ConnectLink.parse("herald://connect?url=http%3A%2F%2F100.64.0.1%3A9119")?.url)
        assertEquals("http://100.64.0.1:9119", ConnectLink.parse("kyllene://connect?url=http%3A%2F%2F100.64.0.1%3A9119")?.url)
        assertEquals(ConnectLink("http://192.168.1.5:9119"), ConnectLink.parse(" http://192.168.1.5:9119 "))
    }

    @Test
    fun anythingElseIsNoLink() {
        assertNull(ConnectLink.parse(null))
        assertNull(ConnectLink.parse("hermes://new-chat"))
        assertNull(ConnectLink.parse("hermes://connect"))
        assertNull(ConnectLink.parse("hermes://connect?url=ftp%3A%2F%2Fx"))
        assertNull(ConnectLink.parse("mailto:someone@example.com"))
        // An own-network address the same as the address is none.
        assertNull(ConnectLink.parse("hermes://connect?url=http%3A%2F%2F10.0.0.2%3A9119&local=http%3A%2F%2F10.0.0.2%3A9119")?.localUrl)
    }

    @Test
    fun theInboxHandsALinkOnOnceAndItsTokenToTheSignInOnce() {
        val link = ConnectLink("http://100.64.0.1:9119", sessionToken = "tok")
        ConnectLinkInbox.offer(link)
        assertEquals(link, ConnectLinkInbox.take())
        assertNull(ConnectLinkInbox.take())
        ConnectLinkInbox.holdToken(link)
        assertEquals("tok", ConnectLinkInbox.takeToken(link.url))
        assertNull(ConnectLinkInbox.takeToken(link.url))
    }

    @Test
    fun theSearchAsksTheOwnSubnetOnlyAndOnlyPrivateOnes() {
        fun link(vararg b: Int, prefix: Int = 24) = HomeSubnet.Link(ByteArray(4) { b[it].toByte() }, prefix)
        val hosts = lanSearchHosts(listOf(link(192, 168, 1, 23)))
        assertEquals(253, hosts.size)
        assertFalse("192.168.1.23" in hosts)
        assertTrue("192.168.1.1" in hosts && "192.168.1.254" in hosts)
        // A VPN's CGNAT address, a public one and a tiny prefix are left alone.
        assertTrue(lanSearchHosts(listOf(link(100, 64, 0, 1), link(8, 8, 8, 8), link(10, 0, 0, 1, prefix = 8))).isEmpty())
        assertEquals(253, lanSearchHosts(listOf(link(10, 1, 2, 3, prefix = 16))).size)
        assertTrue(isPrivateIpv4(byteArrayOf(172.toByte(), 20, 0, 1)))
        assertFalse(isPrivateIpv4(byteArrayOf(172.toByte(), 32, 0, 1)))
    }

    @Test
    fun theSearchListsTheDashboardsThatAnswer() = runTest {
        val client = createHttpClient(MockEngine { request ->
            when (request.url.host) {
                "192.168.1.7" -> respond("""{"version":"0.23.1","auth_required":true}""", HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "application/json"))
                "192.168.1.8" -> respond("<html>router</html>", HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "text/html"))
                else -> respondError(HttpStatusCode.ServiceUnavailable)
            }
        })
        val search = LanGatewaySearch(client, links = { listOf(HomeSubnet.Link(byteArrayOf(192.toByte(), 168.toByte(), 1, 2), 24)) })
        assertEquals(listOf(LanGateway("http://192.168.1.7:9119", "0.23.1", authRequired = true)), search.search())
    }
}

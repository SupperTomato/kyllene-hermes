package dev.hermeskotlin.core.gateway

import dev.hermeskotlin.core.network.createHttpClient
import dev.hermeskotlin.core.storage.InMemoryKeyValueStore
import dev.hermeskotlin.core.transport.TransportDns
import dev.hermeskotlin.core.transport.TransportSocketFactory
import dev.hermeskotlin.core.transport.TransportSwitchEngine
import kotlinx.coroutines.runBlocking
import okhttp3.Dns
import javax.net.SocketFactory
import kotlin.test.assertEquals
import kotlin.test.Test
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

/**
 * The phone's gateway client for a gateway with no way in is built as before Luna had ways in: OkHttp's own socket
 * factory and the system DNS. Only a gateway whose way in is set up goes to the routed copy.
 */
class GatewayEngineDefaultsTest {

    @Test fun aGatewayWithNoWayInGetsTheDefaultSocketFactoryAndDns() = runBlocking {
        val engine = mtlsEngine(ClientCertAliases(), GatewayRepository(InMemoryKeyValueStore()), InMemoryKeyValueStore())
        val switch = assertIs<TransportSwitchEngine>(engine)
        val client = createHttpClient(engine = engine)
        try {
            val okHttp = assertNotNull(client.gatewayOkHttp())
            assertSame(SocketFactory.getDefault(), okHttp.socketFactory)
            assertTrue(okHttp.socketFactory !is TransportSocketFactory)
            assertSame(Dns.SYSTEM, okHttp.dns)
            assertTrue(okHttp.dns !is TransportDns)
            // A gateway with nothing set up goes to that client.
            assertSame(switch.direct, switch.engineFor("gw.fixture.example", 9119))
            assertEquals(0, switch.routedBuilds)
        } finally {
            client.close()
        }
    }
}

package dev.hermeskotlin.wear

import dev.hermeskotlin.wearlink.WatchGateway
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class WatchGatewaysTest {

    @Test
    fun saysWhichIsInUseAndWhichNeedsTheSignInOnThePhone() {
        assertEquals(R.string.wear_port_gateway_in_use, gatewayNote(WatchGateway("https://a.example", "Home", inUse = true)))
        assertEquals(R.string.wear_port_gateway_sign_in, gatewayNote(WatchGateway("https://b.example", "Lab", signedIn = false)))
        assertNull(gatewayNote(WatchGateway("https://c.example", "Work")))
    }

    @Test
    fun theChatListNamesTheGatewayOnlyWithAnotherToSwitchTo() {
        val home = WatchGateway("https://a.example", "Home", inUse = true)
        assertNull(gatewayInUse(emptyList()))
        assertNull(gatewayInUse(listOf(home)))
        assertEquals(home, gatewayInUse(listOf(WatchGateway("https://b.example", "Lab"), home)))
    }
}

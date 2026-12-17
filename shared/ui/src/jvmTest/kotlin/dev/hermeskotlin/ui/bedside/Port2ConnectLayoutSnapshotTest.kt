package dev.hermeskotlin.ui.bedside

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import dev.hermeskotlin.core.gateway.ConnectLink
import dev.hermeskotlin.core.gateway.LanGateway
import dev.hermeskotlin.ui.connect.ConnectQrCode
import dev.hermeskotlin.ui.connect.ConnectSetupHelpers
import dev.hermeskotlin.ui.connect.LanSearchUi
import dev.hermeskotlin.ui.connect.connectQrModules
import dev.hermeskotlin.ui.magpie.magpieSnapshot
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/** Renders this area's new views to PNGs under build/magpie-snapshots, for a look, and checks the pure parts. */
class Port2ConnectLayoutSnapshotTest {

    @Test
    fun nightIsFromTenToSeven() {
        assertTrue(bedsideNight(22))
        assertTrue(bedsideNight(3))
        assertFalse(bedsideNight(7))
        assertFalse(bedsideNight(21))
    }

    @Test
    fun theTimeComesInTheDevicesFormats() {
        val time = bedsideTime(0)
        assertTrue(time.hour in 0..23)
        assertTrue(time.clock.isNotBlank() && time.date.isNotBlank())
    }

    @Test
    fun aSetupLinkMakesAQrCode() {
        val modules = assertNotNull(connectQrModules(ConnectLink("http://192.168.1.5:9119", name = "Home").toUri()))
        assertEquals(modules.size, modules.first().size)
        assertTrue(modules.size >= 21)
    }

    @Test
    fun bedsideFaces() {
        val evening = BedsideTime(21, "9:41 PM", "Thursday, 17 December")
        assertTrue(magpieSnapshot("port2-bedside-idle", 360, 720, dark = true) { BedsideView(evening, BedsideMood.Idle, dim = false, onTalk = {}, onClose = {}) }.length() > 0)
        assertTrue(magpieSnapshot("port2-bedside-working", 360, 720, dark = true) { BedsideView(evening, BedsideMood.Working, dim = false, onTalk = {}, onClose = {}) }.length() > 0)
        val night = BedsideTime(2, "2:10 AM", "Friday, 18 December")
        assertTrue(magpieSnapshot("port2-bedside-night", 360, 720, dark = true) { BedsideView(night, BedsideMood.Night, dim = true, onTalk = {}, onClose = {}) }.length() > 0)
    }

    @Test
    fun connectHelpersAndTheQrCode() {
        val link = ConnectLink("http://100.64.0.1:9119", localUrl = "http://192.168.1.5:9119", name = "Home server")
        val found = LanSearchUi.Found(
            listOf(LanGateway("http://192.168.1.5:9119", "0.23.1", authRequired = true), LanGateway("http://192.168.1.9:9119", "0.22.3", authRequired = false)),
        )
        magpieSnapshot("port2-connect-helpers", 360, 420) {
            Column(Modifier.padding(16.dp)) {
                ConnectSetupHelpers(link, found, onScanned = {}, onSearch = {}, onPick = {}, scanner = { null })
            }
        }
        magpieSnapshot("port2-connect-qr", 300, 300) {
            ConnectQrCode(link.toUri(), "QR", Modifier.padding(20.dp).size(260.dp))
        }
    }
}

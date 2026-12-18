package dev.hermeskotlin.ui.settings

import dev.hermeskotlin.core.settings.*
import kotlin.test.Test
import kotlin.test.assertEquals

class ConnectedDevicesSummaryTest {

    @Test
    fun theRowNamesTheWatchAndThePendantWhileItIsOn() {
        assertEquals(ConnectedDevicesLine.Watch, connectedDevicesLine(AppSettings()))
        assertEquals(
            ConnectedDevicesLine.WatchAndPendant,
            connectedDevicesLine(AppSettings(wear3Device = Wear3DeviceSettings(pendant = true))),
        )
    }
}

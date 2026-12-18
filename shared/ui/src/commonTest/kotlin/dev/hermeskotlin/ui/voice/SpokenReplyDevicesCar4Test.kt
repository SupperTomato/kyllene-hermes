package dev.hermeskotlin.ui.voice

import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals

/** Android Auto (car4): in the car the phone reads, since its sound is the car's. */
class SpokenReplyDevicesCar4Test {
    @AfterTest
    fun reset() = SpokenReplyDevices.reset()

    @Test
    fun aWatchRequestsReplyIsReadOnThePhoneWhileInTheCar() {
        SpokenReplyDevices.watchReader = { _, _, _ -> true }
        SpokenReplyDevices.spokenOn(SpokenDevice.Watch)
        assertEquals(SpokenDevice.Watch, SpokenReplyDevices.deviceFor())

        var inCar = true
        SpokenReplyDevices.inCar = { inCar }
        assertEquals(SpokenDevice.Phone, SpokenReplyDevices.deviceFor())

        // Out of the car the watch reads again.
        inCar = false
        assertEquals(SpokenDevice.Watch, SpokenReplyDevices.deviceFor())
    }
}

package dev.hermeskotlin.android.wake

import dev.hermeskotlin.core.settings.AppSettings
import dev.hermeskotlin.core.settings.WakeListening3Settings
import org.junit.Assert.assertEquals
import org.junit.Test

class WakeListening3WakeModeTest {
    private val on = WakeWanted(on = true, phrases = listOf("Hermes"), language = null, standby = false)
    private val charging = on.copy(whileCharging = true)
    private val screenOff = WakeScene(app = false, screen = false, standby = true, microphone = true)

    @Test
    fun whileChargingIsOffByDefaultAndChangesNothingThen() {
        val wanted = WakeWanted.of(AppSettings(wakePhrase = true))
        assertEquals(false, wanted.whileCharging)
        assertEquals(WakeMode.Off, wakeMode(wanted, screenOff.copy(charging = true)))
    }

    @Test
    fun onAChargerItListensWithTheScreenOff() {
        assertEquals(WakeMode.Standby, wakeMode(charging, screenOff.copy(charging = true)))
        assertEquals(WakeMode.Standby, wakeMode(charging, screenOff.copy(screen = true, charging = true)))
    }

    @Test
    fun unpluggedItStopsUnlessListenInTheBackgroundIsOn() {
        assertEquals(WakeMode.Off, wakeMode(charging, screenOff))
        assertEquals(WakeMode.Off, wakeMode(charging, screenOff.copy(screen = true)))
        assertEquals(WakeMode.Standby, wakeMode(charging.copy(standby = true), screenOff.copy(screen = true)))
    }

    @Test
    fun itNeedsTheServiceUpAndTheMicrophone() {
        assertEquals(WakeMode.Off, wakeMode(charging, screenOff.copy(standby = false, charging = true)))
        assertEquals(WakeMode.Off, wakeMode(charging, screenOff.copy(microphone = false, charging = true)))
    }

    @Test
    fun inSightItStillListensInAWindow() {
        assertEquals(WakeMode.Window, wakeMode(charging, screenOff.copy(app = true, screen = true, charging = true)))
    }

    @Test
    fun theSettingIsRead() {
        val wanted = WakeWanted.of(AppSettings(wakePhrase = true, wakeListening3 = WakeListening3Settings(wakeWhileCharging = true)))
        assertEquals(true, wanted.whileCharging)
    }
}

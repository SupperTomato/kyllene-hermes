package dev.hermeskotlin.android.wake

import dev.hermeskotlin.core.settings.AppSettings
import org.junit.Assert.assertEquals
import org.junit.Test

class PhoneWakeTest {
    private val on = WakeWanted(on = true, phrases = listOf("Hermes"), language = "zh-CN", standby = false)
    private val inSight = WakeScene(app = true, screen = true, standby = false, microphone = true)

    @Test
    fun offByDefault() {
        val wanted = WakeWanted.of(AppSettings())
        assertEquals(false, wanted.on)
        assertEquals(false, wanted.standby)
        assertEquals(WakeMode.Off, wakeMode(wanted, inSight))
    }

    @Test
    fun theDictationLanguageIsTheRecognizers() {
        val wanted = WakeWanted.of(AppSettings(wakePhrase = true, dictationLanguage = "zh-CN"))
        assertEquals("zh-CN", wanted.language)
        assertEquals(listOf("Hermes", "赫尔墨斯"), wanted.phrases)
    }

    @Test
    fun inSightItListensInAWindow() {
        assertEquals(WakeMode.Window, wakeMode(on, inSight))
    }

    @Test
    fun outOfSightOnlyWithTheStandbyUp() {
        val hidden = inSight.copy(app = false)
        assertEquals(WakeMode.Off, wakeMode(on, hidden))
        assertEquals(WakeMode.Off, wakeMode(on.copy(standby = true), hidden))
        assertEquals(WakeMode.Standby, wakeMode(on.copy(standby = true), hidden.copy(standby = true)))
    }

    @Test
    fun neverWithTheScreenOffWithoutTheMicrophoneOrWithoutAPhrase() {
        val standby = on.copy(standby = true)
        assertEquals(WakeMode.Off, wakeMode(standby, inSight.copy(app = false, standby = true, screen = false)))
        assertEquals(WakeMode.Off, wakeMode(on, inSight.copy(microphone = false)))
        assertEquals(WakeMode.Off, wakeMode(on.copy(phrases = emptyList()), inSight))
    }
}

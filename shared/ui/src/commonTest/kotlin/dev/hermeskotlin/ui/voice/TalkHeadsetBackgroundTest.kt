package dev.hermeskotlin.ui.voice

import dev.hermeskotlin.core.auth.AuthApi
import dev.hermeskotlin.core.auth.PersistentCookiesStorage
import dev.hermeskotlin.core.chat.ChatHost
import dev.hermeskotlin.core.connection.*
import dev.hermeskotlin.core.network.createHttpClient
import dev.hermeskotlin.core.sessions.SessionsApi
import dev.hermeskotlin.core.settings.*
import dev.hermeskotlin.core.storage.InMemoryKeyValueStore
import dev.hermeskotlin.core.voice.*
import dev.hermeskotlin.ui.voice.VoiceAudioFixtures.audio
import dev.hermeskotlin.ui.voice.VoiceAudioFixtures.gateway
import io.ktor.client.engine.mock.MockEngine
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** The earphones' button starts Talk out of view (Settings › Voice; upstream PR #646), on fakes for Android's parts. */
class TalkHeadsetBackgroundTest {

    private class Platform : TalkHeadsetPlatform {
        var mic = true
        var otherAudio = false
        var notify = true
        val shown = mutableListOf<String?>()
        var hidden = 0
        var admitted: (() -> Unit)? = null
        var refused: (() -> Unit)? = null
        var released = 0
        override fun microphoneAllowed() = mic
        override fun otherAudioActive() = otherAudio
        override fun canNotify() = notify
        override fun showReady(chatTitle: String?, untilEpochMs: Long) {
            shown += chatTitle
        }

        override fun hideReady() {
            hidden++
        }

        override fun admit(onAdmitted: () -> Unit, onRefused: () -> Unit) {
            admitted = onAdmitted
            refused = onRefused
        }

        override fun releaseAdmission() {
            released++
        }
    }

    private class Setup(
        val background: TalkHeadsetBackground,
        val platform: Platform,
        val mic: HeldMicrophone,
        val visible: MutableStateFlow<Boolean>,
        val settings: MutableStateFlow<AppSettings?>,
        val host: ChatHost,
        val clock: LongArray,
    )

    private fun TestScope.setup(openChat: Boolean = true, on: Boolean = true): Setup {
        val cookies = PersistentCookiesStorage(InMemoryKeyValueStore())
        val http = createHttpClient(MockEngine { error("no REST in this test") }, cookies)
        val connection = GatewayConnection(AuthApi(http, cookies), { _, _ -> error("not connecting") }, backgroundScope)
        val host = ChatHost(connection, SessionsApi(http), backgroundScope)
        if (openChat) host.open(gateway, "stored-1", "Deploys")
        val mic = HeldMicrophone()
        val voice = VoiceController(audio("Is the build green?"), mic, LoggingPlayer(), backgroundScope, backgroundScope)
        val platform = Platform()
        val visible = MutableStateFlow(true)
        val settings = MutableStateFlow<AppSettings?>(AppSettings(talkHeadsetOutOfView = on))
        val clock = longArrayOf(1_000_000L)
        val background = TalkHeadsetBackground(
            host, settings, visible, voice, platform, backgroundScope,
            now = { clock[0] },
            otherVoiceOn = { false },
            tickMs = 1_000L,
        )
        background.start()
        runCurrent()
        return Setup(background, platform, mic, visible, settings, host, clock)
    }

    @AfterTest
    fun forget() = VoiceButton.reset()

    @Test
    fun readyOnlyOutOfViewWithTheSettingOnAndAChatOpen() = runTest {
        val s = setup()
        assertFalse(s.background.ready.value)
        s.visible.value = false
        runCurrent()
        assertTrue(s.background.ready.value)
        assertEquals(listOf<String?>("Deploys"), s.platform.shown)

        s.settings.value = AppSettings(talkHeadsetOutOfView = false)
        runCurrent()
        assertFalse(s.background.ready.value)
        assertEquals(1, s.platform.hidden)

        val none = setup(openChat = false)
        none.visible.value = false
        runCurrent()
        assertFalse(none.background.ready.value)
    }

    @Test
    fun withoutTheMicrophoneOrANotificationItIsntReady() = runTest {
        val s = setup()
        s.platform.notify = false
        s.visible.value = false
        runCurrent()
        assertFalse(s.background.ready.value)
        s.platform.notify = true
        s.platform.mic = false
        s.settings.value = AppSettings(talkHeadsetOutOfView = true, voiceCues = true)
        runCurrent()
        assertFalse(s.background.ready.value)
    }

    @Test
    fun aPressStartsTalkOnlyOnceTheServiceIsInTheForegroundAndASecondSends() = runTest {
        val s = setup()
        s.visible.value = false
        runCurrent()
        assertTrue(s.background.press(VoiceKey.PlayPause, down = true, repeat = 0, downTime = 100, device = 1))
        // Its up and repeats are the same press.
        assertTrue(s.background.press(VoiceKey.PlayPause, down = true, repeat = 1, downTime = 100, device = 1))
        assertTrue(s.background.press(VoiceKey.PlayPause, down = false, repeat = 0, downTime = 100, device = 1))
        runCurrent()
        // Nothing records before the service is let in.
        assertEquals(0, s.mic.recordings)
        assertEquals(VoicePhase.Off, s.background.voice.chat.value.phase)

        s.platform.admitted!!.invoke()
        runCurrent()
        s.mic.started.receive()
        val talking = s.background.voice.chat.first { it.talking }
        assertEquals(VoiceInputMode.Talk, talking.inputMode)
        assertFalse(s.background.ready.value)
        assertTrue(s.background.holdsButton.first())

        // The next press sends what was recorded.
        assertTrue(s.background.press(VoiceKey.PlayPause, down = true, repeat = 0, downTime = 200, device = 1))
        assertEquals(1, s.mic.finishes)
        s.background.voice.stopChat()
    }

    @Test
    fun refusedByAndroidNothingStarts() = runTest {
        val s = setup()
        s.visible.value = false
        runCurrent()
        s.background.press(VoiceKey.PlayPause, down = true, repeat = 0, downTime = 100, device = 1)
        s.platform.refused!!.invoke()
        runCurrent()
        assertEquals(0, s.mic.recordings)
        assertEquals(VoicePhase.Off, s.background.voice.chat.value.phase)
        assertTrue(s.background.ready.value)
    }

    @Test
    fun theChatClosedWhileTheServiceStartedIsntUsed() = runTest {
        val s = setup()
        s.visible.value = false
        runCurrent()
        s.background.press(VoiceKey.PlayPause, down = true, repeat = 0, downTime = 100, device = 1)
        // Signed out meanwhile.
        s.host.close()
        s.platform.admitted!!.invoke()
        runCurrent()
        assertEquals(0, s.mic.recordings)
        assertEquals(1, s.platform.released)
    }

    @Test
    fun musicPlayingOrAnotherKeyLeavesThePressAlone() = runTest {
        val s = setup()
        s.visible.value = false
        runCurrent()
        assertFalse(s.background.press(VoiceKey.Next, down = true, repeat = 0, downTime = 50, device = 1))
        s.platform.otherAudio = true
        assertFalse(s.background.press(VoiceKey.PlayPause, down = true, repeat = 0, downTime = 100, device = 1))
        assertEquals(null, s.platform.admitted)
    }

    @Test
    fun turnedOffFromItsNotificationUntilLunaIsOpenedAgain() = runTest {
        val s = setup()
        s.visible.value = false
        runCurrent()
        s.background.turnOff()
        assertFalse(s.background.ready.value)
        assertFalse(s.background.press(VoiceKey.PlayPause, down = true, repeat = 0, downTime = 100, device = 1))
        s.visible.value = true
        runCurrent()
        s.visible.value = false
        runCurrent()
        assertTrue(s.background.ready.value)
    }

    @Test
    fun readyForHalfAnHourAfterLeaving() = runTest {
        val s = setup()
        s.visible.value = false
        runCurrent()
        assertTrue(s.background.ready.value)
        s.clock[0] += TalkHeadsetBackground.READY_WINDOW_MS - 1
        advanceTimeBy(1_001)
        assertTrue(s.background.ready.value)
        s.clock[0] += 2
        advanceTimeBy(1_001)
        assertFalse(s.background.ready.value)
    }

    @Test
    fun lunaInViewAgainEndsATalkWaitingAtReady() = runTest {
        val s = setup()
        s.visible.value = false
        runCurrent()
        s.background.press(VoiceKey.PlayPause, down = true, repeat = 0, downTime = 100, device = 1)
        s.platform.admitted!!.invoke()
        runCurrent()
        s.mic.started.receive()
        s.background.voice.chat.first { it.talking }
        s.background.voice.end()
        s.background.voice.chat.first { it.waitingToTalk }
        s.visible.value = true
        runCurrent()
        s.background.voice.chat.first { it.phase == VoicePhase.Off }
    }

    @Test
    fun aTalkLeftWaitingAtReadyEndsAfterFiveMinutes() = runTest {
        val s = setup()
        s.visible.value = false
        runCurrent()
        s.background.press(VoiceKey.PlayPause, down = true, repeat = 0, downTime = 100, device = 1)
        s.platform.admitted!!.invoke()
        runCurrent()
        s.mic.started.receive()
        s.background.voice.chat.first { it.talking }
        s.background.voice.end()
        s.background.voice.chat.first { it.waitingToTalk }
        runCurrent()
        advanceTimeBy(TalkHeadsetBackground.READY_IDLE_MS + 1)
        runCurrent()
        assertEquals(VoicePhase.Off, s.background.voice.chat.first { it.phase == VoicePhase.Off }.phase)
    }
}

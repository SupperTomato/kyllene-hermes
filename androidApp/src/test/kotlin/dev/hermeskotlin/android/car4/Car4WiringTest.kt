package dev.hermeskotlin.android.car4

import android.app.Application
import android.os.Looper
import dev.hermeskotlin.android.notify.notifyModule
import dev.hermeskotlin.android.wear.wearModule
import dev.hermeskotlin.android.wear.wearPlatformModule
import dev.hermeskotlin.core.wear.WatchRelay
import dev.hermeskotlin.ui.di.sharedModules
import dev.hermeskotlin.ui.voice.SpokenReplyDevices
import org.junit.After
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.koin.android.ext.koin.androidContext
import org.koin.core.context.startKoin
import org.koin.core.context.stopKoin
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** The car's Koin graph (car4Module) resolves beside the watch's, with a relay of its own, in both flavours. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class Car4WiringTest {
    @After
    fun tearDown() {
        stopKoin()
        SpokenReplyDevices.inCar = { false }
        Car4Presence.reset()
    }

    @Test
    fun theCarsBackendResolvesWithItsOwnRelay() {
        val app = RuntimeEnvironment.getApplication()
        val koin = startKoin {
            androidContext(app)
            modules(sharedModules + notifyModule + wearModule + wearPlatformModule + car4Module)
        }.koin

        val hermes = car4Backend(koin)
        assertSame(hermes, car4Backend(koin))
        assertNotSame(koin.get<WatchRelay>(), koin.get<WatchRelay>(car4Relay))

        // At the app's start only the hook goes in: the phone reads while Android Auto is connected.
        startCar4(app)
        shadowOf(Looper.getMainLooper()).idle()
        assertFalse(SpokenReplyDevices.inCar())
        Car4Presence.projecting(true)
        assertTrue(SpokenReplyDevices.inCar())
    }
}

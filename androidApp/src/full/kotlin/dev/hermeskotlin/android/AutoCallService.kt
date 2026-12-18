package dev.hermeskotlin.android

import android.content.Intent
import androidx.car.app.CarAppService
import androidx.car.app.Screen
import androidx.car.app.Session
import androidx.car.app.model.Action
import androidx.car.app.model.MessageTemplate
import androidx.car.app.model.Template
import androidx.car.app.validation.HostValidator
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import dev.hermeskotlin.android.car4.Car4HomeScreen
import dev.hermeskotlin.android.car4.Car4Presence
import dev.hermeskotlin.android.car4.car4Backend
import org.koin.core.context.GlobalContext

/**
 * Makes the app a calling app in Android Auto, so the car shows its live calls (self-managed Telecom calls, Settings ›
 * Voice › Android call controls) in its own call screen, and a messaging app there (car4): the car's app screen has
 * Talk, the chats read aloud and answered by voice, Call Hermes and the scheduled jobs (car4/Car4Screens.kt).
 *
 * Ported from Giton22/kyllene PR #470 (MIT); the car's screens after SnotacusNexus/hermes-android-conduit e19f985da (MIT).
 */
internal class AutoCallService : CarAppService() {
    override fun createHostValidator(): HostValidator = HostValidator.Builder(this)
        .addAllowedHosts(androidx.car.app.R.array.hosts_allowlist_sample)
        .build()

    override fun onCreateSession(): Session = object : Session() {
        init {
            // While Luna's screens are open in the car its gateway socket stays awake (Car4Presence.orBusy).
            lifecycle.addObserver(object : DefaultLifecycleObserver {
                override fun onCreate(owner: LifecycleOwner) = Car4Presence.screenOpened()
                override fun onDestroy(owner: LifecycleOwner) = Car4Presence.screenClosed()
            })
        }

        override fun onCreateScreen(intent: Intent): Screen {
            val hermes = GlobalContext.getOrNull()?.let { koin -> runCatching { car4Backend(koin) }.getOrNull() }
            if (hermes != null) return Car4HomeScreen(carContext, hermes)
            // The car's screens couldn't start: what the car showed before them.
            return object : Screen(carContext) {
                @Suppress("DEPRECATION") // The header API Car App API level 1 hosts have.
                override fun onGetTemplate(): Template = MessageTemplate.Builder(carContext.getString(R.string.live_calls_car_start_on_phone))
                    .setTitle(carContext.getString(R.string.app_name))
                    .setHeaderAction(Action.APP_ICON)
                    .build()
            }
        }
    }
}

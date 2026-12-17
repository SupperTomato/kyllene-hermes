package dev.hermeskotlin.android

import android.content.Intent
import androidx.car.app.CarAppService
import androidx.car.app.Screen
import androidx.car.app.Session
import androidx.car.app.model.Action
import androidx.car.app.model.MessageTemplate
import androidx.car.app.model.Template
import androidx.car.app.validation.HostValidator

/**
 * Makes the app a calling app in Android Auto, so the car shows its live calls (self-managed Telecom calls, Settings ›
 * Voice › Android call controls) in its own call screen. The car's app screen only says to start a call on the phone.
 *
 * Ported from Giton22/kyllene PR #470 (MIT).
 */
internal class AutoCallService : CarAppService() {
    override fun createHostValidator(): HostValidator = HostValidator.Builder(this)
        .addAllowedHosts(androidx.car.app.R.array.hosts_allowlist_sample)
        .build()

    override fun onCreateSession(): Session = object : Session() {
        override fun onCreateScreen(intent: Intent): Screen = object : Screen(carContext) {
            @Suppress("DEPRECATION") // The header API Car App API level 1 hosts have.
            override fun onGetTemplate(): Template = MessageTemplate.Builder(carContext.getString(R.string.live_calls_car_start_on_phone))
                .setTitle(carContext.getString(R.string.app_name))
                .setHeaderAction(Action.APP_ICON)
                .build()
        }
    }
}

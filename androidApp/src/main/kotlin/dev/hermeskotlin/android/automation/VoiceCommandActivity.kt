package dev.hermeskotlin.android.automation

import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import dev.hermeskotlin.android.HeraldActivity
import dev.hermeskotlin.android.notify.OutOfSight
import dev.hermeskotlin.core.chat.AppLink
import dev.hermeskotlin.core.settings.AppSettings
import dev.hermeskotlin.core.settings.SettingsStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import org.koin.android.ext.android.inject

/**
 * A headset's or car's voice-command button (a long press on Bluetooth earbuds or a head unit sends
 * `android.intent.action.VOICE_COMMAND`, after storm546's hermes-companion-app): starts a voice chat as
 * `hermes://voice-chat` does, with the Default Call Target. Herald has to be the phone's voice-command app for it, which
 * Android asks the first time. Invisible; only while Settings › Phone › Headset voice button is on (AutomationEntryPoints).
 */
class VoiceCommandActivity : Activity(), OutOfSight {
    private val settings: SettingsStore by inject()
    private val scope: CoroutineScope = MainScope()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        scope.launch {
            if (automationAllows(settings) { it.automationHeadsetButton }) {
                startActivity(
                    Intent(this@VoiceCommandActivity, HeraldActivity::class.java)
                        .setAction(Intent.ACTION_VIEW)
                        .setData(Uri.parse("${AppLink.SCHEME}://voice-chat"))
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP),
                )
            }
            finish()
        }
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }
}

/**
 * Whether the automation switch [pick] reads is on, once the stored settings are read (a cold start reads them first).
 * Off when they can't be read in time: a way in that's off by default stays shut.
 */
internal suspend fun automationAllows(settings: SettingsStore, pick: (AppSettings) -> Boolean): Boolean =
    withTimeoutOrNull(3_000) { settings.settings.filterNotNull().first() }?.let(pick) == true

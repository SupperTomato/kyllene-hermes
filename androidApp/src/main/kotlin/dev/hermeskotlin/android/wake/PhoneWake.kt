package dev.hermeskotlin.android.wake

import android.Manifest
import android.app.Application
import android.app.NotificationChannel
import dev.hermeskotlin.android.notify.LiveNotesService
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.media.AudioManager
import android.os.PowerManager
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import androidx.core.net.toUri
import dev.hermeskotlin.android.LunaActivity
import dev.hermeskotlin.android.R
import dev.hermeskotlin.android.assist.LunaAssistService
import dev.hermeskotlin.android.notify.AppVisibility
import dev.hermeskotlin.android.notify.PhoneCallActivity
import dev.hermeskotlin.core.chat.AppLink
import dev.hermeskotlin.core.chat.ChatLinks
import dev.hermeskotlin.core.settings.AppSettings
import dev.hermeskotlin.core.settings.SettingsStore
import dev.hermeskotlin.core.voice.AndroidDeviceDictation
import dev.hermeskotlin.core.voice.dictationLanguageFor
import dev.hermeskotlin.core.voice.handsfree.VoiceMatchRing
import dev.hermeskotlin.ui.voice.WakeListen
import dev.hermeskotlin.ui.voice.WakeListening3Phrases
import dev.hermeskotlin.ui.voice.WakePhraseListener
import dev.hermeskotlin.ui.voice.WakePhrases
import dev.hermeskotlin.ui.voice.isVoiceChatActiveOrStarting
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

/** What the wake phrase settings ask for, as far as listening goes. */
internal data class WakeWanted(
    val on: Boolean,
    val phrases: List<String>,
    val language: String?,
    val standby: Boolean,
    /** The resume phrases, while the resume phrase is on (WakeListening3Phrases). */
    val resume: List<String> = emptyList(),
    /** Listening on a charger, screen on or off (Wake phrase › While charging). */
    val whileCharging: Boolean = false,
) {
    companion object {
        fun of(settings: AppSettings) = WakeWanted(
            on = settings.wakePhrase,
            // The typed phrases, and how this user turned out to say them (WakeListening3Phrases).
            phrases = WakeListening3Phrases.all(settings),
            language = dictationLanguageFor(settings.dictationLanguage)?.tag,
            standby = settings.wakeStandby,
            resume = WakeListening3Phrases.resume(settings),
            whileCharging = settings.wakeListening3.wakeWhileCharging,
        )
    }
}

/** Where the phone stands for the wake phrase: on screen, the screen on, background standby up, the microphone allowed. */
internal data class WakeScene(val app: Boolean, val screen: Boolean, val standby: Boolean, val microphone: Boolean, val charging: Boolean = false)

/** What the wake phrase does in a [WakeScene]. */
internal enum class WakeMode { Off, Window, Standby }

/**
 * Off unless the setting is on, with a phrase and the microphone allowed, and the screen on (a phone in a pocket
 * doesn't listen). With the app on screen: one short window ([WakePhraseListener.SCREEN_WINDOW_MS]) each time it comes
 * on screen or the screen turns on with it showing. Out of sight: only with Listen in the background, once its
 * foreground service is up, again and again.
 */
internal fun wakeMode(wanted: WakeWanted, scene: WakeScene): WakeMode = when {
    !wanted.on || wanted.phrases.isEmpty() || !scene.microphone -> WakeMode.Off
    // On a charger with While charging on, it listens with the screen off too (the standby service up).
    !scene.screen -> if (wanted.whileCharging && scene.charging && scene.standby) WakeMode.Standby else WakeMode.Off
    scene.app -> WakeMode.Window
    (wanted.standby || wanted.whileCharging && scene.charging) && scene.standby -> WakeMode.Standby
    else -> WakeMode.Off
}

/**
 * The phone's wake phrase. Heard with the app on screen, it starts Call Hermes there; heard in the background, it calls
 * the digital assistant up as its gesture does (the panel, or a voice chat with Settings › Voice › Digital assistant on
 * Voice chat), or, with Luna not the phone's assistant, posts a notification that starts Call Hermes when tapped.
 * Its own recognizer (not dictation's), in the dictation language; it lets go of the microphone for a call, dictation,
 * the assistant panel, a phone call or anything playing.
 */
class PhoneWake(
    private val app: Application,
    private val settings: SettingsStore,
    private val visibility: AppVisibility,
    private val links: ChatLinks,
    private val scope: CoroutineScope,
) {
    /** The last seconds the wake listen heard, for Voice Match to check the voice that said it (WakeListening3Wake.kt). */
    private val heardAudio = VoiceMatchRing()
    // Its ears: the recognizer, or the keyword model while it's picked (listen4, Listen4Wake.kt).
    private val listener = WakePhraseListener(dev.hermeskotlin.android.listen4.listen4WakeDictation(app, settings, AndroidDeviceDictation(app, preBuffer = { wakeListening3PreBuffer(settings) }, tap = heardAudio::add), heardAudio::add))
    private val audio = app.getSystemService(AudioManager::class.java)
    private val screen = MutableStateFlow(app.getSystemService(PowerManager::class.java)?.isInteractive != false)

    /** On a charger, for While charging (WakeCharging.kt). */
    private val charging = WakeCharging(app)

    /** Bumped when the microphone may have been allowed since (the app came on screen): read again. */
    private val microphone = MutableStateFlow(microphoneAllowed())

    @OptIn(ExperimentalCoroutinesApi::class)
    fun start() {
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) {
                screen.value = intent.action == Intent.ACTION_SCREEN_ON
            }
        }
        ContextCompat.registerReceiver(
            app, receiver,
            IntentFilter().apply {
                addAction(Intent.ACTION_SCREEN_ON)
                addAction(Intent.ACTION_SCREEN_OFF)
            },
            ContextCompat.RECEIVER_NOT_EXPORTED,
        )
        charging.start()
        // Look to talk and shake to talk, off until turned on (WakeListening3Gestures.kt).
        WakeListening3Gestures.start(app, settings, visibility, links, scope)
        scope.launch(Dispatchers.Main) {
            val wanted = settings.settings.filterNotNull().map(WakeWanted::of).distinctUntilChanged()
            val power = combine(screen, charging.plugged) { on, plugged -> on to plugged }
            combine(wanted, visibility.visible, power, WakeStandbyService.running, microphone) { want, visible, (on, plugged), standby, mic ->
                if (visible) microphone.value = microphoneAllowed()
                // The standby service is started from in sight only: Android lets a microphone service start then. With
                // While charging it stays up off the charger too (listening only on it), to be there when it's plugged in.
                if (want.on && (want.standby || want.whileCharging) && mic) {
                    if (visible) WakeStandbyService.start(app)
                } else {
                    WakeStandbyService.stop(app)
                }
                want to wakeMode(want, WakeScene(visible, on, standby, mic, plugged))
            }.distinctUntilChanged().collectLatest { (want, mode) ->
                when (mode) {
                    WakeMode.Off -> Unit
                    WakeMode.Window -> {
                        val heard = listener.listen(want.phrases + want.resume, want.language, WakePhraseListener.SCREEN_WINDOW_MS, ::busy)
                        // Heard on the watch too a moment ago: that one started (talkwatch4, WakeClaims).
                        if (heard == WakeListen.Heard && wakeListening3VoiceOk(heardAudio) && dev.hermeskotlin.core.wear.WakeOneStart.claims.phoneHeard()) {
                            if (WakeListening3Phrases.isResume(listener.lastWords, want.resume)) links.resumeVoiceChat() else links.follow(AppLink.VoiceChat)
                        }
                    }
                    WakeMode.Standby -> listener.watch(want.phrases + want.resume, want.language, keepOn = { true }, busy = ::busy, onHeard = {
                        if (wakeListening3VoiceOk(heardAudio) && dev.hermeskotlin.core.wear.WakeOneStart.claims.phoneHeard()) {
                            if (WakeListening3Phrases.isResume(listener.lastWords, want.resume)) heardResumeInBackground() else heardInBackground()
                        }
                    })
                }
            }
        }
    }

    /** The microphone is someone else's now: a call, dictation, the assistant, a phone call, or something playing. */
    private fun busy(): Boolean =
        isVoiceChatActiveOrStarting() || PhoneCallActivity.isActive || visibility.assistant.value || LiveNotesService.running.value ||
            audio?.let { it.mode != AudioManager.MODE_NORMAL || it.isMusicActive } == true

    private fun heardInBackground() {
        if (LunaAssistService.wake()) return
        notifyHeard()
    }

    /** The resume phrase out of sight: the last voice chat waits to be opened, a tap away (over the lock screen too). */
    private fun heardResumeInBackground() {
        links.resumeVoiceChat()
        notifyHeard(resume = true)
    }

    /** Luna isn't the phone's assistant: a tap away from Call Hermes, popping up over the lock screen when it can. */
    private fun notifyHeard(resume: Boolean = false) {
        val manager = app.getSystemService(NotificationManager::class.java) ?: return
        manager.createNotificationChannel(
            NotificationChannel(HEARD_CHANNEL, app.getString(R.string.port_assistant_entry_wake_heard_channel), NotificationManager.IMPORTANCE_HIGH),
        )
        val call = PendingIntent.getActivity(
            app, HEARD_REQUEST,
            // The resume phrase's chat is already asked for: the app only has to come up.
            (if (resume) Intent(app, LunaActivity::class.java) else Intent(Intent.ACTION_VIEW, "hermes://voice-chat".toUri(), app, LunaActivity::class.java))
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val notification = NotificationCompat.Builder(app, HEARD_CHANNEL)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(app.getString(R.string.port_assistant_entry_wake_heard_title))
            .setContentText(app.getString(R.string.port_assistant_entry_wake_heard_text))
            .setCategory(NotificationCompat.CATEGORY_CALL)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setContentIntent(call)
            .setFullScreenIntent(call, true)
            .setAutoCancel(true)
            .setTimeoutAfter(HEARD_TIMEOUT_MS)
            .build()
        runCatching { manager.notify(HEARD_ID, notification) }
    }

    private fun microphoneAllowed() =
        ContextCompat.checkSelfPermission(app, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED

    private companion object {
        const val HEARD_CHANNEL = "wake_heard"
        const val HEARD_ID = 0x7a4e
        const val HEARD_REQUEST = 310
        const val HEARD_TIMEOUT_MS = 30_000L
    }
}

package dev.hermeskotlin.android.voice

import android.app.Notification
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.media.AudioDeviceInfo
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.os.PowerManager
import android.os.SystemClock
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import androidx.core.content.ContextCompat
import dev.hermeskotlin.core.settings.SettingsStore
import dev.hermeskotlin.core.settings.deviceSpeechTuning
import dev.hermeskotlin.core.voice.AndroidDeviceSpeech
import dev.hermeskotlin.core.voice.DeviceSpeechTuning
import dev.hermeskotlin.core.voice.NoticePrivacy
import dev.hermeskotlin.core.voice.NoticeSpeech
import dev.hermeskotlin.core.voice.phrasedDeviceSpeechPlan
import dev.hermeskotlin.core.voice.spokenReplyAttributes
import dev.hermeskotlin.ui.voice.isVoiceChatActiveOrStarting
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.launch
import org.koin.android.ext.android.inject
import java.util.Calendar

/**
 * Reads other apps' new notifications aloud (Settings › Voice › Read notifications aloud, off by default): only from
 * the apps picked, and only as the rules in [NoticeSpeech] allow (screen off, headphones in, no call, outside quiet
 * hours, never ongoing, progress, call, alarm or media ones, nor one read already). It speaks with the phone's own
 * voice, ducking what plays, so nothing goes to the gateway; turning the screen on (picking the phone up) stops it.
 * Not over a voice chat, which has the speaker.
 *
 * Android binds it once notification access is granted in its settings; until the switch is on it reads nothing.
 */
class NoticeReaderService : NotificationListenerService() {
    private val settings: SettingsStore by inject()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val recent = NoticeSpeech.Recent()
    private val queue = Channel<String>(QUEUE, BufferOverflow.DROP_OLDEST)
    private val speech by lazy {
        AndroidDeviceSpeech(applicationContext, { settings.settings.value?.deviceSpeechTuning ?: DeviceSpeechTuning() }) { spokenReplyAttributes() }
    }
    private val audio by lazy { getSystemService(AudioManager::class.java) }
    private var reading: Job? = null
    private var speaking: Job? = null
    private var screenWatch: BroadcastReceiver? = null

    override fun onListenerConnected() {
        // The agent-facing features read from this one listener too (messages4/Messages4Listener.kt).
        dev.hermeskotlin.android.messages4.Messages4Listener.connected(this)
        reading?.cancel()
        reading = scope.launch { for (said in queue) say(said) }
        if (screenWatch == null) {
            val watch = object : BroadcastReceiver() {
                // Picked up: what's being read stops, and the rest is dropped.
                override fun onReceive(context: Context, intent: Intent) {
                    if (settings.settings.value?.readNotificationsScreenOff != false) {
                        while (queue.tryReceive().isSuccess) Unit
                        speaking?.cancel()
                    }
                }
            }
            runCatching { ContextCompat.registerReceiver(this, watch, IntentFilter(Intent.ACTION_SCREEN_ON), ContextCompat.RECEIVER_NOT_EXPORTED) }
            screenWatch = watch
        }
    }

    override fun onListenerDisconnected() {
        dev.hermeskotlin.android.messages4.Messages4Listener.disconnected(this)
        reading?.cancel()
        reading = null
        speaking?.cancel()
    }

    override fun onNotificationPosted(sbn: StatusBarNotification, rankingMap: RankingMap?) {
        // Watch rules, forwarding, suggested replies and the Notifications tool, each behind its own switch.
        dev.hermeskotlin.android.messages4.Messages4Listener.posted(this, sbn)
        val prefs = settings.settings.value ?: return
        if (!prefs.readNotificationsAloud) return
        val notice = runCatching { notice(sbn, rankingMap) }.getOrNull() ?: return
        if (NoticeSpeech.skip(prefs, notice, situation()) != null) return
        // A voice chat has the speaker and the microphone.
        if (isVoiceChatActiveOrStarting()) return
        // Who it's from and nothing more, where Settings says so (NoticePrivacy.kt).
        val said = if (prefs.voiceOutput3Phone.noticeSenderOnly) NoticePrivacy.senderOnly(notice.appLabel, notice.title) else NoticeSpeech.phrase(notice)
        if (!recent.fresh(sbn.key, said, SystemClock.elapsedRealtime())) return
        queue.trySend(said)
    }

    override fun onNotificationRemoved(sbn: StatusBarNotification) {
        dev.hermeskotlin.android.messages4.Messages4Listener.removed(sbn)
    }

    override fun onDestroy() {
        screenWatch?.let { runCatching { unregisterReceiver(it) } }
        screenWatch = null
        scope.cancel()
        super.onDestroy()
    }

    /** Says [said], ducking whatever plays meanwhile. */
    private suspend fun say(said: String) {
        val focus = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK)
            .setAudioAttributes(spokenReplyAttributes())
            .build()
        runCatching { audio.requestAudioFocus(focus) }
        // In a voice for its language (Settings › Voice › Reply language); a language no voice speaks is left unsaid.
        val job = scope.launch { runCatching { speech.speakPhrases(phrasedDeviceSpeechPlan(speech, said, settings.settings.value, null, null, onScreen = "")) } }
        speaking = job
        try {
            job.join()
        } finally {
            if (speaking === job) speaking = null
            runCatching { audio.abandonAudioFocusRequest(focus) }
        }
    }

    private fun notice(sbn: StatusBarNotification, rankingMap: RankingMap?): NoticeSpeech.Notice {
        val n = sbn.notification
        val extras = n.extras
        val title = extras.getCharSequence(Notification.EXTRA_TITLE)?.toString().orEmpty()
        val text = (extras.getCharSequence(Notification.EXTRA_BIG_TEXT) ?: extras.getCharSequence(Notification.EXTRA_TEXT))?.toString().orEmpty()
        val ranking = Ranking()
        val silent = rankingMap?.getRanking(sbn.key, ranking) == true &&
            ranking.importance in android.app.NotificationManager.IMPORTANCE_MIN..android.app.NotificationManager.IMPORTANCE_LOW
        val label = runCatching {
            packageManager.getApplicationLabel(packageManager.getApplicationInfo(sbn.packageName, 0)).toString()
        }.getOrDefault("")
        return NoticeSpeech.Notice(
            app = sbn.packageName,
            appLabel = label,
            title = title,
            text = text,
            ongoing = sbn.isOngoing,
            groupSummary = n.flags and Notification.FLAG_GROUP_SUMMARY != 0,
            silent = silent,
            category = n.category,
            own = sbn.packageName == packageName,
        )
    }

    private fun situation(): NoticeSpeech.Situation {
        val power = getSystemService(PowerManager::class.java)
        val now = Calendar.getInstance()
        val mode = runCatching { audio.mode }.getOrDefault(AudioManager.MODE_NORMAL)
        return NoticeSpeech.Situation(
            screenOn = power?.isInteractive == true,
            headphones = headphones(),
            inCall = mode == AudioManager.MODE_IN_CALL || mode == AudioManager.MODE_IN_COMMUNICATION || mode == AudioManager.MODE_RINGTONE,
            minuteOfDay = now.get(Calendar.HOUR_OF_DAY) * 60 + now.get(Calendar.MINUTE),
        )
    }

    /** Headphones, earbuds or a headset are what plays. */
    private fun headphones(): Boolean = runCatching {
        audio.getDevices(AudioManager.GET_DEVICES_OUTPUTS).any { it.type in HEADPHONES }
    }.getOrDefault(false)

    private companion object {
        const val QUEUE = 4
        val HEADPHONES = setOf(
            AudioDeviceInfo.TYPE_WIRED_HEADPHONES,
            AudioDeviceInfo.TYPE_WIRED_HEADSET,
            AudioDeviceInfo.TYPE_BLUETOOTH_A2DP,
            AudioDeviceInfo.TYPE_BLUETOOTH_SCO,
            AudioDeviceInfo.TYPE_USB_HEADSET,
            // TYPE_BLE_HEADSET, from API 31: a literal, so older SDK levels compile and match nothing.
            26,
        )
    }
}

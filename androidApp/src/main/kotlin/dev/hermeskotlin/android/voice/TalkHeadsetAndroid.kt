package dev.hermeskotlin.android.voice

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.AudioManager
import android.media.MediaMetadata
import android.media.session.MediaSession
import android.media.session.PlaybackState
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.Process
import android.util.Log
import android.view.KeyEvent
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import dev.hermeskotlin.android.LunaActivity
import dev.hermeskotlin.android.R
import dev.hermeskotlin.android.notify.AppVisibility
import dev.hermeskotlin.android.notify.VoiceCallKeeper
import dev.hermeskotlin.core.chat.ChatHost
import dev.hermeskotlin.core.settings.SettingsStore
import dev.hermeskotlin.core.voice.InMemoryReadAloudVoices
import dev.hermeskotlin.core.voice.ReadAloudVoices
import dev.hermeskotlin.ui.voice.TalkHeadsetBackground
import dev.hermeskotlin.ui.voice.TalkHeadsetPlatform
import dev.hermeskotlin.ui.voice.VoiceController
import dev.hermeskotlin.ui.voice.isVoiceChatActiveOrStarting
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import org.koin.core.Koin
import java.text.DateFormat
import java.util.Date

/*
 * Android's side of the earphones' Talk out of view (TalkHeadsetBackground; Settings › Voice, off by default): a media
 * session of Luna's own that holds the button only while Talk could take a press, the notice shown meanwhile, and the
 * call service's admission before the microphone opens.
 */

/** The one out-of-view Talk of the app, for the button's receiver and the notice's Turn off. */
internal object TalkHeadsetHolder {
    @Volatile var current: TalkHeadsetBackground? = null
}

/** Starts the earphones' Talk out of view for the app's lifetime. Nothing is ready until its setting is on. */
fun startTalkHeadsetBackground(context: Context, koin: Koin) {
    val main = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    val keeper = koin.get<VoiceCallKeeper>()
    val voice = VoiceController(
        koin.get(), koin.get(), koin.get(), main, koin.get(),
        keepAlive = keeper,
        readAloudVoices = koin.getOrNull<ReadAloudVoices>() ?: InMemoryReadAloudVoices(),
    )
    // No screen shows this Talk's recordings: a failed upload isn't kept for a Retry strip.
    voice.dictationClips = null
    val settings = koin.get<SettingsStore>().settings.stateIn(main, SharingStarted.Eagerly, null)
    val app = context.applicationContext
    val platform = AndroidTalkHeadsetPlatform(app, keeper)
    val background = TalkHeadsetBackground(
        host = koin.get<ChatHost>(),
        settings = settings,
        visible = koin.get<AppVisibility>().visible,
        voice = voice,
        platform = platform,
        scope = main,
    )
    TalkHeadsetHolder.current = background
    background.start()
    val session = TalkHeadsetMediaSession(app, background)
    main.launch { background.holdsButton.distinctUntilChanged().collect { session.hold(it) } }
}

/** Android's answers for [TalkHeadsetBackground]: permissions, other audio, the notice, the call service. */
internal class AndroidTalkHeadsetPlatform(
    private val context: Context,
    private val keeper: VoiceCallKeeper,
) : TalkHeadsetPlatform {
    private val main = Handler(Looper.getMainLooper())

    override fun microphoneAllowed(): Boolean =
        ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED

    override fun otherAudioActive(): Boolean = runCatching {
        val audio = context.getSystemService(AudioManager::class.java) ?: return true
        val mode = audio.mode
        mode == AudioManager.MODE_IN_CALL || mode == AudioManager.MODE_IN_COMMUNICATION || mode == AudioManager.MODE_RINGTONE ||
            audio.isMusicActive
    }.getOrDefault(true)

    override fun canNotify(): Boolean = NotificationManagerCompat.from(context).areNotificationsEnabled()

    override fun showReady(chatTitle: String?, untilEpochMs: Long) {
        if (!canNotify()) return
        val until = DateFormat.getTimeInstance(DateFormat.SHORT).format(Date(untilEpochMs))
        val title = context.getString(R.string.port4_talk4_ready_title)
        val text = chatTitle?.takeIf { it.isNotBlank() }?.let { context.getString(R.string.port4_talk4_ready_text_chat, it, until) }
            ?: context.getString(R.string.port4_talk4_ready_text, until)
        val open = PendingIntent.getActivity(
            context, OPEN_REQUEST, Intent(context, LunaActivity::class.java).setFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val off = PendingIntent.getBroadcast(
            context, OFF_REQUEST, Intent(context, TalkHeadsetReceiver::class.java).setAction(ACTION_TURN_OFF),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val notification = NotificationCompat.Builder(context, channel())
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(title)
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setCategory(NotificationCompat.CATEGORY_STATUS)
            .setContentIntent(open)
            .setTimeoutAfter((untilEpochMs - System.currentTimeMillis()).coerceAtLeast(1_000L))
            .addAction(0, context.getString(R.string.port4_talk4_ready_turn_off), off)
            .build()
        runCatching { NotificationManagerCompat.from(context).notify(NOTIFICATION_ID, notification) }
            .onFailure { Log.w(TAG, "Couldn't show the earphone button's notice", it) }
    }

    override fun hideReady() {
        runCatching { NotificationManagerCompat.from(context).cancel(NOTIFICATION_ID) }
    }

    override fun admit(onAdmitted: () -> Unit, onRefused: () -> Unit) {
        var settled = false
        fun settle(admitted: Boolean) {
            if (settled) return
            settled = true
            if (admitted) onAdmitted() else onRefused()
        }
        // The call service, as a voice chat holds it; its own notification shows from here, with End.
        val held = keeper.hold(onEnd = { TalkHeadsetHolder.current?.voice?.stopChat() }, onLost = { main.post { settle(false) } })
        if (!held) {
            settle(false)
            return
        }
        val started = android.os.SystemClock.uptimeMillis()
        val check = object : Runnable {
            override fun run() {
                when {
                    settled -> Unit
                    keeper.inForeground -> settle(true)
                    !keeper.holding || android.os.SystemClock.uptimeMillis() - started > ADMIT_TIMEOUT_MS -> {
                        releaseAdmission()
                        settle(false)
                    }
                    else -> main.postDelayed(this, ADMIT_POLL_MS)
                }
            }
        }
        main.post(check)
    }

    override fun releaseAdmission() {
        // A voice chat that took the service up keeps it.
        if (!isVoiceChatActiveOrStarting()) keeper.release()
    }

    private fun channel(): String {
        context.getSystemService(NotificationManager::class.java)?.createNotificationChannel(
            NotificationChannel(CHANNEL, context.getString(R.string.port4_talk4_ready_channel), NotificationManager.IMPORTANCE_LOW),
        )
        return CHANNEL
    }

    internal companion object {
        const val TAG = "TalkHeadset"
        const val CHANNEL = "talk_headset_ready"
        const val NOTIFICATION_ID = 0x544b
        const val OPEN_REQUEST = 0x544b
        const val OFF_REQUEST = 0x544c
        const val ACTION_TURN_OFF = "dev.hermeskotlin.talkheadset.TURN_OFF"
        const val ADMIT_TIMEOUT_MS = 5_000L
        const val ADMIT_POLL_MS = 50L
    }
}

/**
 * Luna's media session for the earphones' Talk out of view: active only while [TalkHeadsetBackground.holdsButton].
 * It claims no playback (stopped while waiting) and plays nothing; Android sends it the button when Luna played
 * last. Only presses Android itself or Bluetooth delivers are taken (the caller is checked on Android 9 and later;
 * before that the session's callback takes none), and its button receiver isn't exported.
 */
internal class TalkHeadsetMediaSession(private val context: Context, private val background: TalkHeadsetBackground) {
    private var session: MediaSession? = null

    fun hold(on: Boolean) {
        if (!on) {
            session?.isActive = false
            return
        }
        val active = session ?: MediaSession(context, "Luna Talk").also { created ->
            created.setCallback(object : MediaSession.Callback() {
                override fun onMediaButtonEvent(mediaButtonIntent: Intent): Boolean {
                    if (!trustedCaller(created)) return false
                    return handle(mediaButtonIntent) || super.onMediaButtonEvent(mediaButtonIntent)
                }

                override fun onStop() {
                    if (trustedCaller(created)) background.voice.stopChat()
                }
            })
            created.setMetadata(MediaMetadata.Builder().putString(MediaMetadata.METADATA_KEY_TITLE, "Hermes Talk").build())
            bindReceiver(created)
            session = created
        }
        active.setPlaybackState(
            PlaybackState.Builder()
                .setActions(PlaybackState.ACTION_PLAY_PAUSE or PlaybackState.ACTION_PLAY or PlaybackState.ACTION_PAUSE or PlaybackState.ACTION_STOP)
                .setState(PlaybackState.STATE_STOPPED, PlaybackState.PLAYBACK_POSITION_UNKNOWN, 0f)
                .build(),
        )
        active.isActive = true
    }

    private fun bindReceiver(session: MediaSession) {
        val receiver = ComponentName(context, TalkHeadsetReceiver::class.java)
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                session.setMediaButtonBroadcastReceiver(receiver)
            } else {
                val intent = Intent(Intent.ACTION_MEDIA_BUTTON).setComponent(receiver)
                @Suppress("DEPRECATION")
                session.setMediaButtonReceiver(PendingIntent.getBroadcast(context, 0, intent, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT))
            }
        }.onFailure { Log.w(AndroidTalkHeadsetPlatform.TAG, "Couldn't bind the button's receiver", it) }
    }

    private fun trustedCaller(session: MediaSession): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.P) return false
        val info = runCatching { session.currentControllerInfo }.getOrNull() ?: return false
        return talkHeadsetTrustedCaller(info.uid, info.packageName, Process.myUid()) { uid, pkg ->
            val pm = context.packageManager
            pm.getPackagesForUid(uid)?.contains(pkg) == true && pm.checkSignatures("android", pkg) == PackageManager.SIGNATURE_MATCH
        }
    }

    companion object {
        /** One media-button intent to the out-of-view Talk; true when it took the press. */
        internal fun handle(intent: Intent?): Boolean {
            if (intent?.action != Intent.ACTION_MEDIA_BUTTON) return false
            val event = intent.keyEvent() ?: return false
            val background = TalkHeadsetHolder.current ?: return false
            val key = voiceKey(event.keyCode) ?: return false
            if (event.action != KeyEvent.ACTION_DOWN && event.action != KeyEvent.ACTION_UP) return false
            val downTime = event.downTime.takeIf { it > 0 } ?: event.eventTime
            return background.press(key, event.action == KeyEvent.ACTION_DOWN, event.repeatCount, downTime, event.deviceId)
        }
    }
}

/**
 * Who may press the button for Talk out of view: Luna itself, Android's system and Bluetooth, or Android's own
 * signed SystemUI or Bluetooth apps. Any other app is refused, whatever package name it gives.
 */
internal fun talkHeadsetTrustedCaller(uid: Int, packageName: String, ownUid: Int, platformSigned: (Int, String) -> Boolean): Boolean {
    if (uid < 0) return false
    if (uid == ownUid || uid == Process.SYSTEM_UID || uid == BLUETOOTH_UID || uid == 0) return true
    return (packageName == "com.android.systemui" || packageName == "com.android.bluetooth") && platformSigned(uid, packageName)
}

/** Android's Bluetooth uid (Process.BLUETOOTH_UID is hidden before API 29's public list). */
private const val BLUETOOTH_UID = 1002

/** The button's receiver (not exported: only Android sends to it) and the notice's Turn off. */
class TalkHeadsetReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        when (intent?.action) {
            Intent.ACTION_MEDIA_BUTTON -> TalkHeadsetMediaSession.handle(intent)
            AndroidTalkHeadsetPlatform.ACTION_TURN_OFF -> TalkHeadsetHolder.current?.turnOff()
                ?: NotificationManagerCompat.from(context).cancel(AndroidTalkHeadsetPlatform.NOTIFICATION_ID)
        }
    }
}

@Suppress("DEPRECATION")
private fun Intent.keyEvent(): KeyEvent? =
    if (Build.VERSION.SDK_INT >= 33) getParcelableExtra(Intent.EXTRA_KEY_EVENT, KeyEvent::class.java) else getParcelableExtra(Intent.EXTRA_KEY_EVENT)

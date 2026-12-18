package dev.hermeskotlin.android.notify

import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.util.Log
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import dev.hermeskotlin.core.settings.SettingsStore
import dev.hermeskotlin.core.voice.IncomingSystemCallFailure
import dev.hermeskotlin.core.voice.LiveSystemCall
import dev.hermeskotlin.core.voice.VoiceKeepAlive
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import dev.hermeskotlin.android.LunaActivity
import dev.hermeskotlin.core.voice.VoiceCallNotice
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.koin.android.ext.android.get
import org.koin.android.ext.android.inject

/**
 * Keeps a voice chat going with the screen off or another app in front, like a call: a microphone
 * foreground service, which is the only way Android lets an app keep listening out of sight. Its
 * notification's End ends the chat.
 */
class VoiceCallService : Service() {

    private val notifications: ChatNotifications by inject()
    private val keeper: VoiceCallKeeper by inject()
    private var callNotification: Job? = null
    /** The floating bubble over other apps, where Settings › Voice has it on (VoiceChatBubble). */
    private var bubble: VoiceChatBubble? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_END -> {
                keeper.end()
                return START_NOT_STICKY
            }
            ACTION_MUTE, ACTION_UNMUTE -> {
                keeper.mute(intent.action == ACTION_MUTE)
                return START_NOT_STICKY
            }
        }
        val end = endIntent(this)
        // Into the foreground first, always: a service started this way and stopped before it is a crash.
        if (!foreground(end, keeper.telecomName.value)) return START_NOT_STICKY
        if (!keeper.started()) {
            // The chat ended while it was starting: it was left to stop here.
            stopSelf()
        } else {
            // A call registered with Android's call controls shows as one: its name, and the phone-call type.
            callNotification?.cancel()
            callNotification = CoroutineScope(Dispatchers.Main.immediate).launch {
                keeper.telecomName.collect { name -> if (keeper.holding) foreground(end, name) }
            }
            bubble = bubble ?: VoiceChatBubble(this, keeper.shownNotice, get<AppVisibility>().visible, get(), onOpen = {
                runCatching { openIntent(this).send() }
                keeper.opened()
            }, onStop = keeper::end).also { it.start() }
        }
        return START_NOT_STICKY
    }

    private fun foreground(end: PendingIntent, name: String?): Boolean = try {
        // Types are Android 10+; the microphone one, 11+; the phone-call one (a Telecom call), 14+.
        var type = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE else 0
        if (name != null && Build.VERSION.SDK_INT >= 34) type = type or ServiceInfo.FOREGROUND_SERVICE_TYPE_PHONE_CALL
        // What the chat said last, if it said anything before the service came up (or before the call was named).
        val notification = runCatching { keeper.notification(name) }.getOrElse { notifications.voiceCall(end, telecomName = name) }
        ServiceCompat.startForeground(this, ChatNotifications.VOICE_ID, notification, type)
        true
    } catch (e: Exception) {
        // Android 14+ refuses a microphone service without the permission, or from the background.
        Log.w("VoiceCallService", "Couldn't keep the voice chat up", e)
        keeper.lost()
        stopSelf()
        false
    }

    override fun onDestroy() {
        bubble?.close()
        bubble = null
        callNotification?.cancel()
        keeper.stopped()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    internal companion object {
        const val ACTION_END = "dev.hermeskotlin.voice.END"
        const val ACTION_MUTE = "dev.hermeskotlin.voice.MUTE"
        const val ACTION_UNMUTE = "dev.hermeskotlin.voice.UNMUTE"
        /** Set on the intent a tap on the call opens Luna with: the voice screen comes back. */
        const val EXTRA_OPEN_VOICE = "open_voice_call"

        fun endIntent(context: Context): PendingIntent = PendingIntent.getService(
            context, 0, Intent(context, VoiceCallService::class.java).setAction(ACTION_END), PendingIntent.FLAG_IMMUTABLE,
        )

        fun muteIntent(context: Context, muted: Boolean): PendingIntent = PendingIntent.getService(
            context, 1, Intent(context, VoiceCallService::class.java).setAction(if (muted) ACTION_UNMUTE else ACTION_MUTE),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )

        fun openIntent(context: Context): PendingIntent = PendingIntent.getActivity(
            context, 2,
            Intent(context, LunaActivity::class.java)
                .setAction(Intent.ACTION_MAIN)
                .addCategory(Intent.CATEGORY_LAUNCHER)
                .setFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                .putExtra(EXTRA_OPEN_VOICE, true),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
    }
}

/**
 * [VoiceKeepAlive] on Android: holds [VoiceCallService] up for the voice chat. All on the main thread, as the
 * service's callbacks and the voice chat are.
 */
class VoiceCallKeeper(
    private val context: Context,
    settings: SettingsStore,
    private val notifications: () -> ChatNotifications? = { null },
) : VoiceKeepAlive {

    /** Android's call controls for live calls (Telecom), when Settings › Voice turns them on. */
    internal val telecom = TelecomLiveCalls(context, settings)
    internal val telecomName = telecom.name
    override val incomingLiveCall = telecom.incoming

    override fun supportsCallControls() = telecom.supported

    override suspend fun registerLiveCall(name: String, onMute: (Boolean) -> Unit, onEnd: () -> Unit): LiveSystemCall? =
        if (holding) telecom.register(name, onMute, onEnd) else null

    override suspend fun attachIncomingLiveCall(id: String, onMute: (Boolean) -> Unit, onEnd: () -> Unit): LiveSystemCall? =
        if (holding) telecom.attachIncoming(id, onMute, onEnd) else null

    override suspend fun handOffIncomingCallToApp(id: String): Boolean = telecom.handOffIncomingCallToApp(id)

    override fun incomingCallFailure(id: String): IncomingSystemCallFailure? = telecom.incomingFailure(id)

    private var onEnd: (() -> Unit)? = null
    private var onMute: ((Boolean) -> Unit)? = null
    private var onOpen: (() -> Unit)? = null
    /** The notice last shown, so a service started after it was given still says it. */
    private var notice: VoiceCallNotice? = null
        set(value) {
            field = value
            _shownNotice.value = value
        }
    private val _shownNotice = MutableStateFlow<VoiceCallNotice?>(null)
    /** What the call's notification says now, for the floating bubble to say too. */
    internal val shownNotice: StateFlow<VoiceCallNotice?> = _shownNotice.asStateFlow()
    private var onLost: (() -> Unit)? = null
    private val _held = MutableStateFlow(false)
    /** A voice chat holds it. */
    private var wanted = false
        set(value) {
            field = value
            _held.value = value
        }

    /** A voice chat or a call is on, holding the microphone. */
    val holding: Boolean get() = wanted
    /** [holding], to follow. */
    val held: StateFlow<Boolean> = _held.asStateFlow()
    /** The service is in the foreground, so it may be stopped. */
    private var foreground = false

    /** Held and in the foreground now: the microphone may open from the background (TalkHeadsetAndroid). */
    val inForeground: Boolean get() = foreground && wanted

    override fun hold(onEnd: () -> Unit, onLost: () -> Unit): Boolean = try {
        this.onEnd = onEnd
        this.onLost = onLost
        wanted = true
        ContextCompat.startForegroundService(context, Intent(context, VoiceCallService::class.java))
        true
    } catch (e: Exception) {
        // Refused, e.g. from the background; the chat then ends when the app goes away.
        Log.w("VoiceCallService", "Couldn't keep the voice chat up", e)
        forget()
        false
    }

    override fun controls(onMute: (Boolean) -> Unit, onOpen: () -> Unit) {
        this.onMute = onMute
        this.onOpen = onOpen
    }

    override val showsNotices: Boolean get() = true

    override fun show(notice: VoiceCallNotice) {
        this.notice = notice
        if (foreground && wanted) notifications()?.updateVoiceCall(notification())
    }

    /** The call's notification as it should read now. */
    internal fun notification(name: String? = telecomName.value): android.app.Notification {
        val now = notice
        val n = notifications() ?: error("no notifications")
        return n.voiceCall(
            VoiceCallService.endIntent(context),
            now,
            now?.let { VoiceCallService.muteIntent(context, it.muted) },
            VoiceCallService.openIntent(context),
            telecomName = name,
        )
    }

    /** The notification's Mute or Unmute. */
    internal fun mute(on: Boolean) {
        onMute?.invoke(on)
    }

    /** The notification itself was tapped, opening Luna. */
    fun opened() {
        onOpen?.invoke()
    }

    override fun release() {
        forget()
        // One still starting stops itself once it's in the foreground (started).
        if (foreground) context.stopService(Intent(context, VoiceCallService::class.java))
    }

    /** The service is in the foreground; false when the chat ended meanwhile, so it should stop. */
    internal fun started(): Boolean {
        foreground = wanted
        return wanted
    }

    internal fun stopped() {
        foreground = false
    }

    /** The service couldn't go into the foreground after all. */
    internal fun lost() {
        val lost = onLost
        forget()
        lost?.invoke()
    }

    /** The notification's End. */
    fun end() {
        val end = onEnd
        if (end == null) release() else end()
    }

    private fun forget() {
        wanted = false
        onEnd = null
        onLost = null
        onMute = null
        onOpen = null
        notice = null
    }
}

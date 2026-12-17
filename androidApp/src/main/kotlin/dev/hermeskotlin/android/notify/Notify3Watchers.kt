package dev.hermeskotlin.android.notify

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.os.Build
import android.os.PowerManager
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import dev.hermeskotlin.android.R
import dev.hermeskotlin.core.chat.ChatHost
import dev.hermeskotlin.core.chat.ChatState
import dev.hermeskotlin.core.chat.SessionWatcher
import dev.hermeskotlin.core.chat.SubagentStatus
import dev.hermeskotlin.core.connection.ConnectionState
import dev.hermeskotlin.core.connection.GatewayConnection
import dev.hermeskotlin.core.notify3.Notify3Cue
import dev.hermeskotlin.core.notify3.Notify3CueLimiter
import dev.hermeskotlin.core.notify3.Notify3CuePlayer
import dev.hermeskotlin.core.notify3.Notify3DesktopAway
import dev.hermeskotlin.core.notify3.Notify3DesktopReplies
import dev.hermeskotlin.core.notify3.Notify3Kind
import dev.hermeskotlin.core.notify3.Notify3LocalTurns
import dev.hermeskotlin.core.notify3.Notify3Tester
import dev.hermeskotlin.core.notify3.Notify3Tone
import dev.hermeskotlin.core.notify3.notify3BuzzPattern
import dev.hermeskotlin.core.notify3.notify3Cues
import dev.hermeskotlin.core.notify3.notify3ToneSamples
import dev.hermeskotlin.core.settings.SettingsStore
import dev.hermeskotlin.core.wear.WatchRelay
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * The open chat as round 3's notifications follow it: which turns this phone started (for Desktop messages), its
 * sub-agents finishing out of sight, and, in sight, the reply-finished sound and the turn's buzzes.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class Notify3ChatWatch(
    private val context: Context,
    private val host: ChatHost,
    private val watcher: SessionWatcher,
    private val relay: WatchRelay,
    private val settings: SettingsStore,
    private val visibility: AppVisibility,
    private val gate: Notify3Gate,
    private val player: Notify3CuePlayer,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val limiter = Notify3CueLimiter()

    fun start() {
        scope.launch {
            host.session.flatMapLatest { it?.state ?: flowOf(null) }.collect(::follow)
        }
        // A followed chat's turn wasn't started here: the phone didn't send it.
        scope.launch {
            watcher.turnStarts.collect { id -> Notify3LocalTurns.started(id, System.currentTimeMillis(), here = false) }
        }
    }

    private var previous: ChatState? = null

    private fun follow(state: ChatState?) {
        val before = previous
        previous = state
        state ?: return
        val now = System.currentTimeMillis()
        val visible = visibility.visible.value
        val id = state.storedSessionId
        if (state.running && before?.running != true && id != null) {
            // In sight, or the watch's turn, it's this phone's; out of sight, a turn nobody here sent came from elsewhere.
            Notify3LocalTurns.started(id, now, here = visible || relay.busy.value)
        }
        val prefs = settings.settings.value ?: return
        if (!visible && prefs.notifySubagents && before != null && before.storedSessionId == state.storedSessionId) {
            subagentsDone(before, state)
        }
        if (visible) cues(before, state, prefs.replyFinishedSound, prefs.replyFinishedTone, prefs.turnHaptics)
    }

    private fun cues(before: ChatState?, state: ChatState, sound: Boolean, tone: Notify3Tone, haptics: Boolean) {
        if (!sound && !haptics) return
        val cues = notify3Cues(before, state)
        if (cues.isEmpty()) return
        val now = System.currentTimeMillis()
        val chat = state.storedSessionId.orEmpty()
        if (sound && Notify3Cue.Finished in cues && limiter.tone(chat, now)) player.tone(tone)
        if (haptics && !powerSave()) cues.lastOrNull { limiter.buzz(it, now) }?.let(player::buzz)
    }

    private fun powerSave(): Boolean = (context.getSystemService(Context.POWER_SERVICE) as? PowerManager)?.isPowerSaveMode == true

    /** Each sub-agent that was working and now is done or failed: told once, with its goal. */
    private fun subagentsDone(before: ChatState, state: ChatState) {
        val was = before.subagents.associateBy { it.id }
        for (agent in state.subagents) {
            val old = was[agent.id] ?: continue
            if (!old.status.live || agent.status.live) continue
            if (agent.status != SubagentStatus.Done && agent.status != SubagentStatus.Failed) continue
            val failed = agent.status == SubagentStatus.Failed
            val title = context.getString(if (failed) R.string.notify3_subagent_failed else R.string.notify3_subagent_done)
            val text = agent.goal.ifBlank { state.title.orEmpty() }.take(MAX_TEXT)
            val body = listOfNotNull(text.takeIf { it.isNotBlank() }, agent.summary?.take(MAX_TEXT)).joinToString("\n\n")
            val notification = NotificationCompat.Builder(context, Notify3Gate.CHANNEL_SUBAGENTS)
                .setSmallIcon(R.drawable.ic_notification)
                .setColor(ContextCompat.getColor(context, R.color.notification_accent))
                .setContentTitle(title)
                .setContentText(text)
                .setSubText(state.title)
                .setStyle(NotificationCompat.BigTextStyle().bigText(body))
                .setAutoCancel(true)
                .setCategory(NotificationCompat.CATEGORY_STATUS)
                .setContentIntent(openChat(context, state.storedSessionId, state.title))
                .build()
            gate.post(Notify3Kind.Subagent, agent.id, Notify3Gate.SUBAGENT_ID, notification)
        }
    }

    private companion object {
        const val MAX_TEXT = 400
    }
}

/**
 * The gateway going away and coming back while Kyllene keeps the connection out of sight (Notifications anywhere,
 * or a turn running): "Lost the gateway" once it's been gone a minute, "back online" when it returns. Off by
 * default (Settings › Notifications › Gateway status). Battery Saver's pause and signing out aren't losing it.
 */
class Notify3GatewayStatus(
    private val context: Context,
    private val connection: GatewayConnection,
    private val settings: SettingsStore,
    private val visibility: AppVisibility,
    private val saver: BatterySaver,
    private val gate: Notify3Gate,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var wasConnected = false
    private var toldLost = false
    private var lostTimer: Job? = null

    fun start() {
        scope.launch {
            combine(connection.state, saver.paused) { state, paused -> state to paused }.collect { (state, paused) ->
                when (state) {
                    is ConnectionState.Connected -> {
                        lostTimer?.cancel()
                        if (toldLost) tell(lost = false)
                        toldLost = false
                        wasConnected = true
                    }
                    is ConnectionState.Reconnecting, is ConnectionState.Failed -> if (wasConnected && !paused && lostTimer?.isActive != true && !toldLost) {
                        lostTimer = launch {
                            delay(LOST_AFTER_MS)
                            if (!visibility.visible.value && settings.settings.value?.notifyGatewayStatus == true) {
                                tell(lost = true)
                                toldLost = true
                            }
                        }
                    }
                    // Closed on purpose (signed out, Battery Saver, switched gateway): not lost.
                    else -> {
                        lostTimer?.cancel()
                        wasConnected = false
                    }
                }
            }
        }
    }

    private fun tell(lost: Boolean) {
        val notification = NotificationCompat.Builder(context, Notify3Gate.CHANNEL_SYSTEM)
            .setSmallIcon(R.drawable.ic_notification)
            .setColor(ContextCompat.getColor(context, R.color.notification_accent))
            .setContentTitle(context.getString(if (lost) R.string.notify3_gateway_lost else R.string.notify3_gateway_back))
            .setContentText(context.getString(if (lost) R.string.notify3_gateway_lost_text else R.string.notify3_gateway_back_text))
            .setAutoCancel(true)
            .setOnlyAlertOnce(!lost)
            .setCategory(NotificationCompat.CATEGORY_STATUS)
            .setContentIntent(openChat(context, null, null))
            .build()
        gate.post(Notify3Kind.System, null, Notify3Gate.SYSTEM_ID, notification)
    }

    private companion object {
        const val LOST_AFTER_MS = 60_000L
    }
}

/**
 * The Desktop messages rule for [ReplyNotices]: a reply to a turn this phone started always notifies; one to a turn
 * started elsewhere per the setting, "away" read from a patched gateway when it says, else from how long ago that
 * turn's prompt came.
 */
internal fun notify3DesktopRule(settings: SettingsStore, connection: GatewayConnection): suspend (String) -> Boolean = rule@{ storedId ->
    val setting = settings.settings.value?.notifyDesktopReplies ?: Notify3DesktopReplies.Always
    if (setting == Notify3DesktopReplies.Always) return@rule true
    val (here, startedAt) = withContext(Dispatchers.Main) { Notify3LocalTurns.startedHere(storedId) to Notify3LocalTurns.startedAtMillis(storedId) }
    val presence = if (!here && setting == Notify3DesktopReplies.WhenAway) Notify3DesktopAway.ask(connection) else null
    Notify3DesktopAway.notifies(setting, here, startedAt, System.currentTimeMillis(), presence)
}

/** A tap that opens Kyllene, on [storedId]'s chat when given. */
internal fun openChat(context: Context, storedId: String?, title: String?): android.app.PendingIntent {
    val intent = android.content.Intent(context, dev.hermeskotlin.android.HeraldActivity::class.java)
        .setAction(android.content.Intent.ACTION_MAIN)
        .addCategory(android.content.Intent.CATEGORY_LAUNCHER)
        .setFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK or android.content.Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED)
    if (storedId != null) {
        intent.putExtra(ChatNotifications.EXTRA_OPEN_SESSION, storedId).putExtra(ChatNotifications.EXTRA_OPEN_TITLE, title)
            .addFlags(android.content.Intent.FLAG_ACTIVITY_CLEAR_TOP or android.content.Intent.FLAG_ACTIVITY_SINGLE_TOP)
    }
    return android.app.PendingIntent.getActivity(
        context, ("n3:" + storedId.orEmpty()).hashCode(), intent,
        android.app.PendingIntent.FLAG_IMMUTABLE or android.app.PendingIntent.FLAG_UPDATE_CURRENT,
    )
}

/**
 * The phone's cue player: the reply-finished tone, made in the app and played as a notification sound (so the
 * phone's sound settings and Do Not Disturb apply), and the turn's buzzes.
 */
class Notify3AndroidCues(private val context: Context) : Notify3CuePlayer {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    override fun tone(tone: Notify3Tone) {
        scope.launch {
            val samples = notify3ToneSamples(tone, SAMPLE_RATE)
            val track = runCatching {
                AudioTrack.Builder()
                    .setAudioAttributes(
                        AudioAttributes.Builder()
                            .setUsage(AudioAttributes.USAGE_NOTIFICATION_EVENT)
                            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                            .build(),
                    )
                    .setAudioFormat(
                        AudioFormat.Builder()
                            .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                            .setSampleRate(SAMPLE_RATE)
                            .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                            .build(),
                    )
                    .setTransferMode(AudioTrack.MODE_STATIC)
                    .setBufferSizeInBytes(samples.size * 2)
                    .build()
            }.getOrNull() ?: return@launch
            try {
                track.write(samples, 0, samples.size)
                track.play()
                delay(samples.size * 1000L / SAMPLE_RATE + 100)
            } finally {
                runCatching { track.stop() }
                track.release()
            }
        }
    }

    override fun buzz(cue: Notify3Cue) {
        val vibrator = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            (context.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as? VibratorManager)?.defaultVibrator
        } else {
            @Suppress("DEPRECATION")
            context.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
        } ?: return
        if (!vibrator.hasVibrator()) return
        runCatching { vibrator.vibrate(VibrationEffect.createWaveform(notify3BuzzPattern(cue), -1)) }
    }

    private companion object {
        const val SAMPLE_RATE = 44_100
    }
}

/**
 * Settings › Notifications › Send a test: one notification through the same rules as the rest (so quiet hours and
 * hiding text show as they would), proof that Kyllene may post and how its notifications look.
 */
class Notify3AndroidTester(private val context: Context, private val gate: Notify3Gate) : Notify3Tester {
    override fun sendTest(): Boolean {
        val notification = NotificationCompat.Builder(context, Notify3Gate.CHANNEL_SYSTEM)
            .setSmallIcon(R.drawable.ic_notification)
            .setColor(ContextCompat.getColor(context, R.color.notification_accent))
            .setContentTitle(context.getString(R.string.notify3_test_title))
            .setContentText(context.getString(R.string.notify3_test_text))
            .setAutoCancel(true)
            .setContentIntent(openChat(context, null, null))
            .build()
        return gate.post(Notify3Kind.Test, null, Notify3Gate.SYSTEM_ID + 1, notification)
    }
}

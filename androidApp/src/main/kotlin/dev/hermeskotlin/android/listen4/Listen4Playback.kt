package dev.hermeskotlin.android.listen4

import android.Manifest
import android.annotation.SuppressLint
import android.app.Activity
import android.app.Application
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioPlaybackCaptureConfiguration
import android.media.AudioRecord
import android.media.MediaMetadata
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import android.os.Build
import android.os.Bundle
import android.os.IBinder
import androidx.annotation.RequiresApi
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import dev.hermeskotlin.android.LunaActivity
import dev.hermeskotlin.android.R
import dev.hermeskotlin.core.chat.AppLink
import dev.hermeskotlin.core.chat.ChatLinks
import dev.hermeskotlin.core.settings.SettingsStore
import dev.hermeskotlin.core.voice.engines.OnDeviceSpeech
import dev.hermeskotlin.core.voice.listen4.Listen4Capture
import dev.hermeskotlin.core.voice.listen4.Listen4CaptureProblem
import dev.hermeskotlin.core.voice.listen4.Listen4CaptureState
import dev.hermeskotlin.core.voice.listen4.Listen4Chunker
import dev.hermeskotlin.core.voice.listen4.Listen4PlaybackCapture
import dev.hermeskotlin.core.voice.listen4.Listen4TranscribeQueue
import dev.hermeskotlin.core.voice.listen4.listen4Draft
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import org.koin.android.ext.koin.androidContext
import org.koin.core.Koin
import org.koin.core.context.GlobalContext
import org.koin.dsl.module
import kotlin.concurrent.Volatile

/** listen4 on the phone: other apps' audio written down (Settings › Voice, off by default). */
val listen4AndroidModule = module {
    single { Listen4PlaybackController(androidContext(), get(), get()) }
    single<Listen4PlaybackCapture> { get<Listen4PlaybackController>() }
}

/**
 * Starts listen4 with the app (HermesApplication, one line): the capture's consent screen and service follow the
 * switch, so while it's off Android has neither, and turning it off stops a capture under way and forgets its text.
 */
fun startListen4(app: Application, koin: Koin) {
    val settings = koin.get<SettingsStore>()
    val scope = koin.get<CoroutineScope>()
    scope.launch(Dispatchers.Default) {
        settings.settings.filterNotNull().map { it.listen4.playbackCapture }.distinctUntilChanged().collect { on ->
            if (!on) koin.getOrNull<Listen4PlaybackController>()?.let { it.stop(); it.clear() }
            listen4Enable(app, Listen4CaptureActivity::class.java, on)
            listen4Enable(app, Listen4PlaybackService::class.java, on)
        }
    }
}

private fun listen4Enable(context: Context, component: Class<*>, on: Boolean) {
    val name = ComponentName(context, component)
    val state = if (on) PackageManager.COMPONENT_ENABLED_STATE_ENABLED else PackageManager.COMPONENT_ENABLED_STATE_DISABLED
    if (context.packageManager.getComponentEnabledSetting(name) == state) return
    runCatching { context.packageManager.setComponentEnabledSetting(name, state, PackageManager.DONT_KILL_APP) }
}

/**
 * The capture as Settings sees it. Start asks Android's consent (every time), then [Listen4PlaybackService] captures
 * and writes down until Stop; the transcript waits here (in memory only) until it's put in a chat or cleared.
 */
class Listen4PlaybackController(
    private val context: Context,
    private val settings: SettingsStore,
    private val links: ChatLinks,
) : Listen4PlaybackCapture {
    internal val state = MutableStateFlow(Listen4Capture())
    override val capture: StateFlow<Listen4Capture> = state.asStateFlow()

    /** The service capturing now. */
    @Volatile internal var running: Listen4PlaybackService? = null

    internal fun speech(): OnDeviceSpeech? = runCatching { GlobalContext.getOrNull()?.getOrNull<OnDeviceSpeech>() }.getOrNull()

    /** The speech model to write it down with: the one picked in Settings › Voice if it's downloaded, else any that is. */
    internal fun model(): String? {
        val speech = speech() ?: return null
        val picked = settings.settings.value?.onDeviceSpeechModel
        return (listOfNotNull(picked) + speech.models.map { it.id }).firstOrNull { runCatching { speech.installed(it) }.getOrDefault(false) }
    }

    override fun supported(): Boolean = Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && speech() != null

    override fun start() {
        when (state.value.state) {
            Listen4CaptureState.Asking, is Listen4CaptureState.Capturing, Listen4CaptureState.Finishing -> return
            else -> Unit
        }
        if (!supported()) {
            state.value = Listen4Capture(Listen4CaptureState.Failed(Listen4CaptureProblem.Capture))
            return
        }
        if (model() == null) {
            state.value = Listen4Capture(Listen4CaptureState.Failed(Listen4CaptureProblem.NoModel))
            return
        }
        state.value = Listen4Capture(Listen4CaptureState.Asking)
        try {
            context.startActivity(Intent(context, Listen4CaptureActivity::class.java).setAction(Listen4CaptureActivity.ACTION_CONSENT).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        } catch (e: Exception) {
            state.value = Listen4Capture(Listen4CaptureState.Failed(Listen4CaptureProblem.Capture, e.message))
        }
    }

    override fun stop() {
        running?.finish()
        // Asked but not answered: nothing runs yet.
        state.update { if (it.state == Listen4CaptureState.Asking) it.copy(state = Listen4CaptureState.Idle) else it }
    }

    override fun clear() {
        state.update {
            when (it.state) {
                is Listen4CaptureState.Capturing, Listen4CaptureState.Finishing, Listen4CaptureState.Asking -> it
                else -> Listen4Capture()
            }
        }
    }

    override fun toNewChat(): Boolean {
        val text = listen4Draft(state.value)
        if (text.isBlank()) return false
        // Into the composer only: the user reads it and sends it, or doesn't.
        links.newChatFromLink(AppLink.NewChatWith(text = text, profile = null, title = null, send = false))
        return true
    }

    internal fun refused() {
        state.update { if (it.state == Listen4CaptureState.Asking) it.copy(state = Listen4CaptureState.Failed(Listen4CaptureProblem.Refused)) else it }
    }
}

private fun controller(): Listen4PlaybackController? = runCatching { GlobalContext.getOrNull()?.getOrNull<Listen4PlaybackController>() }.getOrNull()

/**
 * Asks Android's consent to capture (ACTION_CONSENT) and hands the answer to [Listen4PlaybackService]; or, from the
 * ready notification (ACTION_OPEN), puts the transcript in a new chat and brings Luna up. Draws nothing.
 */
class Listen4CaptureActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (savedInstanceState != null) return finish()
        when (intent?.action) {
            ACTION_OPEN -> {
                controller()?.toNewChat()
                getSystemService(NotificationManager::class.java)?.cancel(READY_ID)
                startActivity(
                    Intent(this, LunaActivity::class.java)
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP),
                )
                finish()
            }
            ACTION_CONSENT -> {
                val projections = getSystemService(MediaProjectionManager::class.java)
                if (projections == null) {
                    controller()?.refused()
                    return finish()
                }
                @Suppress("DEPRECATION") // One result, from a screen with nothing of its own: the plain way.
                startActivityForResult(projections.createScreenCaptureIntent(), REQUEST)
            }
            else -> finish()
        }
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        @Suppress("DEPRECATION")
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == REQUEST) {
            if (resultCode == RESULT_OK && data != null) {
                try {
                    ContextCompat.startForegroundService(
                        this,
                        Intent(this, Listen4PlaybackService::class.java).putExtra(EXTRA_RESULT, resultCode).putExtra(EXTRA_DATA, data),
                    )
                } catch (e: Exception) {
                    controller()?.state?.value = Listen4Capture(Listen4CaptureState.Failed(Listen4CaptureProblem.Capture, e.message))
                }
            } else {
                controller()?.refused()
            }
        }
        finish()
    }

    companion object {
        const val ACTION_CONSENT = "io.github.suppertomato.luna.listen4.CONSENT"
        const val ACTION_OPEN = "io.github.suppertomato.luna.listen4.OPEN"
        private const val REQUEST = 4_402
        internal const val EXTRA_RESULT = "listen4_result"
        internal const val EXTRA_DATA = "listen4_data"
        internal const val READY_ID = 0x7a41
    }
}

/**
 * Captures what other apps play (Android 10+'s playback capture: media, games and unlabelled audio of apps that
 * allow it; never calls) with a notification up and a Stop on it, cuts it into stretches, and has the downloaded
 * speech model write each down on the phone. Stops after an hour by itself.
 */
class Listen4PlaybackService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var projection: MediaProjection? = null
    private var record: AudioRecord? = null
    private var reading: Job? = null
    private var queue: Listen4TranscribeQueue? = null
    private var failure: String? = null
    private var finishing = false

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            finish()
            return START_NOT_STICKY
        }
        @Suppress("DEPRECATION")
        val data = intent?.getParcelableExtra<Intent>(Listen4CaptureActivity.EXTRA_DATA)
        if (data == null || projection != null || Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
            if (projection == null) stopSelf(startId)
            return START_NOT_STICKY
        }
        // In the foreground before the projection is taken: Android requires it.
        ServiceCompat.startForeground(this, CAPTURE_ID, capturing(), ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION)
        try {
            start(intent.getIntExtra(Listen4CaptureActivity.EXTRA_RESULT, 0), data)
        } catch (e: Exception) {
            fail(Listen4CaptureProblem.Capture, e.message)
        }
        return START_NOT_STICKY
    }

    @SuppressLint("MissingPermission") // Checked just before.
    @RequiresApi(Build.VERSION_CODES.Q)
    private fun start(resultCode: Int, data: Intent) {
        val controller = controller() ?: error("Luna isn't ready.")
        val speech = controller.speech()
        val model = controller.model()
        if (speech == null || model == null) return fail(Listen4CaptureProblem.NoModel, null)
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            return fail(Listen4CaptureProblem.Capture, "No microphone permission")
        }
        val projections = getSystemService(MediaProjectionManager::class.java) ?: error("No capture on this phone.")
        val p = projections.getMediaProjection(resultCode, data) ?: error("Android didn't hand the audio over.")
        projection = p
        p.registerCallback(object : MediaProjection.Callback() {
            override fun onStop() = finish()
        }, null)
        val config = AudioPlaybackCaptureConfiguration.Builder(p)
            .addMatchingUsage(AudioAttributes.USAGE_MEDIA)
            .addMatchingUsage(AudioAttributes.USAGE_GAME)
            .addMatchingUsage(AudioAttributes.USAGE_UNKNOWN)
            .build()
        val rate = SAMPLE_RATE
        val min = AudioRecord.getMinBufferSize(rate, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
        val r = AudioRecord.Builder()
            .setAudioFormat(AudioFormat.Builder().setEncoding(AudioFormat.ENCODING_PCM_16BIT).setSampleRate(rate).setChannelMask(AudioFormat.CHANNEL_IN_MONO).build())
            .setBufferSizeInBytes(maxOf(min, rate * 2))
            .setAudioPlaybackCaptureConfig(config)
            .build()
        record = r
        r.startRecording()
        if (r.recordingState != AudioRecord.RECORDSTATE_RECORDING) error("Playback capture didn't start.")
        val started = System.currentTimeMillis()
        controller.state.value = Listen4Capture(Listen4CaptureState.Capturing(started), nowPlaying = listen4NowPlaying(this))
        controller.running = this
        val q = Listen4TranscribeQueue(scope, controller.state, transcribe = { pcm -> speech.transcribe(model, pcm, null) }, onFailed = { failure = it })
        queue = q
        reading = scope.launch(Dispatchers.IO) {
            val chunker = Listen4Chunker()
            val buffer = ShortArray(rate / 10)
            var sound = false
            while (isActive) {
                val n = r.read(buffer, 0, buffer.size)
                if (n < 0) break
                if (n == 0) continue
                if (!sound && (0 until n).any { kotlin.math.abs(buffer[it].toInt()) > SOUND }) {
                    sound = true
                    controller.state.update { now -> (now.state as? Listen4CaptureState.Capturing)?.let { now.copy(state = it.copy(heardSound = true)) } ?: now }
                }
                chunker.add(buffer, n).forEach(q::add)
                if (System.currentTimeMillis() - started > Listen4Chunker.MAX_CAPTURE_MS) break
            }
            chunker.flush()?.let(q::add)
            // Read to its end (Stop, an hour, Android stopping the projection): the rest is written down.
            launch(Dispatchers.Main) { finish() }
        }
    }

    /** Stops capturing once, writes down what's left, then says the transcript is ready. */
    internal fun finish() {
        if (finishing) return
        finishing = true
        val controller = controller()
        controller?.state?.update { if (it.state is Listen4CaptureState.Capturing) it.copy(state = Listen4CaptureState.Finishing) else it }
        scope.launch {
            reading?.let { it.cancel(); it.join() }
            runCatching { record?.stop() }
            runCatching { record?.release() }
            runCatching { projection?.stop() }
            record = null
            projection = null
            queue?.drain()
            queue?.close()
            val now = controller?.state?.value
            if (controller != null && now != null) {
                controller.running = null
                val failed = failure
                controller.state.value = now.copy(
                    state = when {
                        now.state is Listen4CaptureState.Failed -> now.state
                        now.transcript.isBlank() && failed != null -> Listen4CaptureState.Failed(Listen4CaptureProblem.Transcription, failed)
                        else -> Listen4CaptureState.Done
                    },
                )
                if (now.transcript.isNotBlank()) ready()
            }
            launch(Dispatchers.Main) {
                ServiceCompat.stopForeground(this@Listen4PlaybackService, ServiceCompat.STOP_FOREGROUND_REMOVE)
                stopSelf()
            }
        }
    }

    private fun fail(problem: Listen4CaptureProblem, detail: String?) {
        controller()?.state?.value = Listen4Capture(Listen4CaptureState.Failed(problem, detail))
        finish()
    }

    override fun onDestroy() {
        controller()?.let { if (it.running === this) it.running = null }
        reading?.cancel()
        runCatching { record?.release() }
        runCatching { projection?.stop() }
        controller()?.state?.update { if (it.state is Listen4CaptureState.Capturing || it.state == Listen4CaptureState.Finishing) it.copy(state = Listen4CaptureState.Done) else it }
        scope.cancel()
        super.onDestroy()
    }

    private fun channel(manager: NotificationManager?) {
        manager?.createNotificationChannel(NotificationChannel(CHANNEL, getString(R.string.listen4_capture_channel), NotificationManager.IMPORTANCE_LOW))
    }

    private fun capturing(): Notification {
        channel(getSystemService(NotificationManager::class.java))
        val stop = PendingIntent.getService(
            this, STOP_REQUEST, Intent(this, Listen4PlaybackService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        return NotificationCompat.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_notification)
            .setColor(ContextCompat.getColor(this, R.color.notification_accent))
            .setContentTitle(getString(R.string.listen4_capture_title))
            .setContentText(getString(R.string.listen4_capture_text))
            .setUsesChronometer(true)
            .setOngoing(true)
            .setCategory(NotificationCompat.CATEGORY_STATUS)
            .addAction(0, getString(R.string.listen4_capture_stop), stop)
            .build()
    }

    /** The transcript is ready: a tap puts it in a new chat, unsent. */
    private fun ready() {
        val manager = getSystemService(NotificationManager::class.java) ?: return
        channel(manager)
        val open = PendingIntent.getActivity(
            this, OPEN_REQUEST,
            Intent(this, Listen4CaptureActivity::class.java).setAction(Listen4CaptureActivity.ACTION_OPEN).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val notification = NotificationCompat.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_notification)
            .setColor(ContextCompat.getColor(this, R.color.notification_accent))
            .setContentTitle(getString(R.string.listen4_ready_title))
            .setContentText(getString(R.string.listen4_ready_text))
            .setContentIntent(open)
            .setAutoCancel(true)
            .build()
        runCatching { manager.notify(Listen4CaptureActivity.READY_ID, notification) }
    }

    private companion object {
        const val ACTION_STOP = "io.github.suppertomato.luna.listen4.STOP"
        const val CHANNEL = "listen4_capture"
        const val CAPTURE_ID = 0x7a40
        const val STOP_REQUEST = 4_403
        const val OPEN_REQUEST = 4_404
        const val SAMPLE_RATE = 16_000

        /** A sample louder than this means something is playing (about -50 dB). */
        const val SOUND = 100
    }
}

/**
 * What a media app says it's playing (title, artist, app), where Luna already has notification access (Read
 * notifications aloud); null otherwise. Read once, as a capture starts.
 */
internal fun listen4NowPlaying(context: Context): String? = runCatching {
    val manager = context.getSystemService(MediaSessionManager::class.java) ?: return null
    for (listener in listOf(dev.hermeskotlin.android.voice.NoticeReaderService::class.java)) {
        val sessions = runCatching { manager.getActiveSessions(ComponentName(context, listener)) }.getOrNull().orEmpty()
        val playing = sessions.firstOrNull { it.playbackState?.state == PlaybackState.STATE_PLAYING } ?: continue
        val meta = playing.metadata
        val what = listOfNotNull(
            meta?.getString(MediaMetadata.METADATA_KEY_TITLE)?.takeIf { it.isNotBlank() },
            meta?.getString(MediaMetadata.METADATA_KEY_ARTIST)?.takeIf { it.isNotBlank() },
        ).joinToString(" – ")
        val app = runCatching {
            val pm = context.packageManager
            pm.getApplicationLabel(pm.getApplicationInfo(playing.packageName, 0)).toString()
        }.getOrNull()
        return listOfNotNull(what.takeIf { it.isNotBlank() }, app).joinToString(", ").takeIf { it.isNotBlank() }
    }
    null
}.getOrNull()

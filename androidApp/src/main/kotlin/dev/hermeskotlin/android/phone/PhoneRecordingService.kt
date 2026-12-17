package dev.hermeskotlin.android.phone

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.media.MediaRecorder
import android.net.Uri
import android.os.Build
import android.os.IBinder
import android.os.SystemClock
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import dev.hermeskotlin.android.HeraldActivity
import dev.hermeskotlin.android.R
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** A recording the agent asked for that has ended, waiting for `stop` to hand it over. */
data class PhoneRecording(val uri: Uri, val shownAt: String, val durationMs: Long, val sizeBytes: Long) {
    val name: String get() = shownAt.substringAfterLast('/')
}

/** Where the agent's recording stands, for the tool and the service: one at a time, process-wide. */
object PhoneRecordings {
    sealed interface State {
        data object Idle : State

        data class Recording(val startedAtElapsed: Long, val maxSeconds: Int) : State

        /** Ended (stopped, at its cap, or by the notification's Stop) and not handed over yet. */
        data class Done(val recording: PhoneRecording) : State

        data class Failed(val why: String) : State
    }

    private val _state = MutableStateFlow<State>(State.Idle)
    val state: StateFlow<State> = _state.asStateFlow()

    internal fun set(state: State) {
        _state.value = state
    }

    /** The recording that ended, taken once. */
    fun take(): PhoneRecording? = (state.value as? State.Done)?.recording?.also { _state.value = State.Idle }
}

/**
 * Records from the microphone for `phone_record_audio`, as a foreground service of the microphone type with a
 * notification (and its Stop) up the whole time, into the phone's Recordings/Kyllene folder as AAC in MP4 (.m4a). It
 * stops at the cap it was started with.
 */
class PhoneRecordingService : Service() {
    private var recorder: MediaRecorder? = null
    private var output: PhoneMediaFile? = null
    private var startedAt = 0L

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_START -> start(intent.getIntExtra(EXTRA_MAX_SECONDS, 300))
            ACTION_STOP -> finish()
            else -> stopSelf()
        }
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        if (recorder != null) finish()
        super.onDestroy()
    }

    private fun start(maxSeconds: Int) {
        if (recorder != null) return
        try {
            val type = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE else 0
            ServiceCompat.startForeground(this, NOTIFICATION_ID, notification(), type)
        } catch (e: Exception) {
            // Android 14 and later refuse a microphone service started while Kyllene isn't in front.
            fail(getString(R.string.pt2_record_not_allowed))
            return
        }
        val out = try {
            PhoneMediaFile.create(this, PhoneMediaFile.Kind.Recording, MIME)
        } catch (e: Exception) {
            fail(getString(R.string.pt2_record_no_file))
            return
        }
        output = out
        try {
            recorder = newRecorder().apply {
                setAudioSource(MediaRecorder.AudioSource.MIC)
                setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
                setAudioEncoder(MediaRecorder.AudioEncoder.AAC)
                setAudioEncodingBitRate(BIT_RATE)
                setAudioSamplingRate(SAMPLE_RATE)
                setAudioChannels(1)
                setMaxDuration(maxSeconds * 1000)
                setOnInfoListener { _, what, _ -> if (what == MediaRecorder.MEDIA_RECORDER_INFO_MAX_DURATION_REACHED) finish() }
                setOutputFile(out.descriptor.fileDescriptor)
                prepare()
                start()
            }
            startedAt = SystemClock.elapsedRealtime()
            PhoneRecordings.set(PhoneRecordings.State.Recording(startedAt, maxSeconds))
        } catch (e: Exception) {
            recorder?.release()
            recorder = null
            out.discard(this)
            output = null
            fail(getString(R.string.pt2_record_mic_busy))
        }
    }

    private fun finish() {
        val r = recorder ?: run {
            stopSelf()
            return
        }
        recorder = null
        val out = output!!
        output = null
        val duration = SystemClock.elapsedRealtime() - startedAt
        val ok = try {
            r.stop()
            true
        } catch (e: RuntimeException) {
            // Stopped before anything was written.
            false
        } finally {
            r.release()
        }
        if (ok) {
            val size = out.publish(this)
            PhoneRecordings.set(PhoneRecordings.State.Done(PhoneRecording(out.uri, out.shownAt, duration, size)))
        } else {
            out.discard(this)
            PhoneRecordings.set(PhoneRecordings.State.Failed(getString(R.string.pt2_record_too_short)))
        }
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    private fun fail(why: String) {
        PhoneRecordings.set(PhoneRecordings.State.Failed(why))
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    @Suppress("DEPRECATION")
    private fun newRecorder(): MediaRecorder = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) MediaRecorder(this) else MediaRecorder()

    private fun notification(): Notification {
        val manager = getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(
            NotificationChannel(CHANNEL, getString(R.string.pt2_record_channel), NotificationManager.IMPORTANCE_LOW).apply {
                description = getString(R.string.pt2_record_channel_description)
            },
        )
        val stop = PendingIntent.getService(
            this, 0, Intent(this, PhoneRecordingService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val open = PendingIntent.getActivity(
            this, 0,
            Intent(this, HeraldActivity::class.java).setAction(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED),
            PendingIntent.FLAG_IMMUTABLE,
        )
        return NotificationCompat.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_notification)
            .setColor(ContextCompat.getColor(this, R.color.notification_accent))
            .setContentTitle(getString(R.string.pt2_record_title))
            .setContentText(getString(R.string.pt2_record_text))
            .setUsesChronometer(true)
            .setWhen(System.currentTimeMillis())
            .setOngoing(true)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .setContentIntent(open)
            .addAction(0, getString(R.string.pt2_record_stop), stop)
            .build()
    }

    companion object {
        const val MIME = "audio/mp4"
        private const val CHANNEL = "agent_recording"
        private const val NOTIFICATION_ID = 0x4b52
        private const val BIT_RATE = 96_000
        private const val SAMPLE_RATE = 44_100
        private const val ACTION_START = "dev.hermeskotlin.android.phone.RECORD_START"
        private const val ACTION_STOP = "dev.hermeskotlin.android.phone.RECORD_STOP"
        private const val EXTRA_MAX_SECONDS = "max_seconds"

        /** From an activity or the app in front: Android refuses a microphone service started from the background. */
        fun start(context: Context, maxSeconds: Int) {
            ContextCompat.startForegroundService(
                context,
                Intent(context, PhoneRecordingService::class.java).setAction(ACTION_START).putExtra(EXTRA_MAX_SECONDS, maxSeconds),
            )
        }

        fun stop(context: Context) {
            context.startService(Intent(context, PhoneRecordingService::class.java).setAction(ACTION_STOP))
        }
    }
}

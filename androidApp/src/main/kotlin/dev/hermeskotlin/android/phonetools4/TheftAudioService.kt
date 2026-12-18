package dev.hermeskotlin.android.phonetools4

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.media.MediaRecorder
import android.os.Build
import android.os.IBinder
import android.os.SystemClock
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import dev.hermeskotlin.android.LunaActivity
import dev.hermeskotlin.android.R
import dev.hermeskotlin.core.phonetools4.AntiTheftStore
import dev.hermeskotlin.core.phonetools4.TheftEvent
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.koin.core.context.GlobalContext
import java.io.File

/**
 * Anti-theft's ambient audio (round 4, phonetools4 [R4-1-27]): a short clip from the microphone, as a foreground
 * service of the microphone type with its notification up the whole time (Android shows its microphone dot too), into
 * anti-theft's own folder on the phone. Started from [TheftCaptureActivity], since Android refuses a microphone service
 * started while no screen of Luna's shows. The clip stays on the phone until the user shares or deletes it.
 */
class TheftAudioService : Service() {
    private var recorder: MediaRecorder? = null
    private var file: File? = null
    private var startedAt = 0L

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_START -> start(intent.getIntExtra(EXTRA_SECONDS, 30).coerceIn(5, 120))
            ACTION_STOP -> finish()
            else -> stopSelf()
        }
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        if (recorder != null) finish()
        super.onDestroy()
    }

    private fun start(seconds: Int) {
        if (recorder != null) return
        try {
            val type = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE else 0
            ServiceCompat.startForeground(this, NOTIFICATION_ID, notification(), type)
        } catch (e: Exception) {
            fail(getString(R.string.ptl4_theft_audio_not_allowed))
            return
        }
        val out = TheftFiles.newFile(this, "audio", "m4a")
        file = out
        try {
            recorder = newRecorder().apply {
                setAudioSource(MediaRecorder.AudioSource.MIC)
                setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
                setAudioEncoder(MediaRecorder.AudioEncoder.AAC)
                setAudioEncodingBitRate(64_000)
                setAudioSamplingRate(44_100)
                setAudioChannels(1)
                setMaxDuration(seconds * 1000)
                setOnInfoListener { _, what, _ -> if (what == MediaRecorder.MEDIA_RECORDER_INFO_MAX_DURATION_REACHED) finish() }
                setOutputFile(out.absolutePath)
                prepare()
                start()
            }
            startedAt = SystemClock.elapsedRealtime()
            _state.value = State.Recording(seconds)
        } catch (e: Exception) {
            recorder?.release()
            recorder = null
            out.delete()
            file = null
            fail(getString(R.string.ptl4_theft_audio_busy))
        }
    }

    private fun finish() {
        val r = recorder ?: run {
            stopSelf()
            return
        }
        recorder = null
        val out = file
        file = null
        val seconds = ((SystemClock.elapsedRealtime() - startedAt) / 1000).toInt()
        val ok = runCatching { r.stop() }.isSuccess
        r.release()
        if (ok && out != null && out.length() > 0) {
            runCatching { GlobalContext.getOrNull()?.getOrNull<AntiTheftStore>()?.note(TheftEvent.Kind.Audio, "${seconds}s") }
            _state.value = State.Done(seconds, out)
        } else {
            out?.delete()
            _state.value = State.Failed(getString(R.string.ptl4_theft_audio_busy))
        }
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    private fun fail(why: String) {
        _state.value = State.Failed(why)
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    @Suppress("DEPRECATION")
    private fun newRecorder(): MediaRecorder = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) MediaRecorder(this) else MediaRecorder()

    private fun notification(): Notification {
        TheftNotices.channel(this)
        val stop = PendingIntent.getService(
            this, 0, Intent(this, TheftAudioService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val open = PendingIntent.getActivity(
            this, 0,
            Intent(this, LunaActivity::class.java).setAction(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED),
            PendingIntent.FLAG_IMMUTABLE,
        )
        return NotificationCompat.Builder(this, TheftNotices.CHANNEL)
            .setSmallIcon(R.drawable.ic_notification)
            .setColor(ContextCompat.getColor(this, R.color.notification_accent))
            .setContentTitle(getString(R.string.ptl4_theft_notice_title))
            .setContentText(getString(R.string.ptl4_theft_audio_recording))
            .setUsesChronometer(true)
            .setWhen(System.currentTimeMillis())
            .setOngoing(true)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .setContentIntent(open)
            .addAction(0, getString(R.string.ptl4_theft_audio_stop), stop)
            .build()
    }

    sealed interface State {
        data object Idle : State

        data class Recording(val seconds: Int) : State

        data class Done(val seconds: Int, val file: File) : State

        data class Failed(val why: String) : State
    }

    companion object {
        private val _state = MutableStateFlow<State>(State.Idle)
        val state: StateFlow<State> = _state.asStateFlow()
        private const val NOTIFICATION_ID = 0x7034
        private const val ACTION_START = "dev.hermeskotlin.android.phonetools4.THEFT_AUDIO_START"
        private const val ACTION_STOP = "dev.hermeskotlin.android.phonetools4.THEFT_AUDIO_STOP"
        private const val EXTRA_SECONDS = "seconds"

        /** From a screen of Luna's that shows (the capture screen): Android refuses it from the background. */
        fun start(context: Context, seconds: Int) {
            _state.value = State.Idle
            ContextCompat.startForegroundService(
                context,
                Intent(context, TheftAudioService::class.java).setAction(ACTION_START).putExtra(EXTRA_SECONDS, seconds),
            )
        }
    }
}

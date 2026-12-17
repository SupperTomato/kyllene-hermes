package dev.hermeskotlin.android.phone

import android.app.Activity
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.MediaRecorder
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import dev.hermeskotlin.android.R
import dev.hermeskotlin.core.phone.PhoneTool
import dev.hermeskotlin.core.phone.PhoneToolException
import dev.hermeskotlin.core.phone.tools3.parseScreenRecordArgs
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.io.File
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

/** How a screen recording ended. */
internal sealed interface Tools3Recording {
    data object Cancelled : Tools3Recording
    data class Failed(val why: String) : Tools3Recording
    data class Saved(val file: File, val seconds: Int, val width: Int, val height: Int) : Tools3Recording
}

/**
 * `phone_screen_record`: records a few seconds of the phone's screen (up to 30) as an MP4, for showing a bug or what an
 * app does, and puts it on the gateway for the agent. Asked first every time; then Android's own screen-capture consent
 * shows too (every time), and a notification stays up while it records. Without sound. Behaviour after hermes-android's
 * android_screen_record (ScreenRecorder, MIT), built on MediaProjection with a foreground service of its own.
 */
internal class Tools3ScreenRecord(
    private val context: Context,
    private val confirmations: PhoneConfirmations,
    private val uploads: PhoneToolUploads?,
) {
    suspend fun run(args: JsonObject): JsonObject {
        val request = parseScreenRecordArgs(args)
        val key = UUID.randomUUID().toString()
        val outcome = CompletableDeferred<Tools3Recording>()
        waiting[key] = outcome
        try {
            val question = confirmations.text(R.string.pt3_screenrec_question, request.seconds) +
                if (request.send) "\n" + confirmations.text(R.string.pt3_screenrec_question_send) else ""
            confirmations.confirm(PhoneTool.ScreenRecord, question, confirmations.text(R.string.pt3_screenrec_title), needsActivity = true, always = true) { from ->
                from.startActivity(Tools3ScreenConsentActivity.intent(from, key, request.seconds))
            }
            val result = withTimeoutOrNull((request.seconds + SETTLE_S) * 1000L) { outcome.await() }
                ?: throw PhoneToolException("The screen recording didn't finish in time.")
            return when (result) {
                Tools3Recording.Cancelled -> throw PhoneToolException("The user didn't let Android record the screen.")
                is Tools3Recording.Failed -> throw PhoneToolException(result.why)
                is Tools3Recording.Saved -> try {
                    val path = if (request.send) {
                        (uploads ?: throw PhoneToolException("The phone can't send files to the gateway right now."))
                            .upload(Uri.fromFile(result.file), "screen-" + System.currentTimeMillis() + ".mp4", "video/mp4")
                    } else null
                    buildJsonObject {
                        put("recorded_seconds", result.seconds)
                        put("width", result.width)
                        put("height", result.height)
                        put("size_bytes", result.file.length())
                        put("mime", "video/mp4")
                        if (path != null) {
                            put("path", path)
                            put("note", "The recording is on the gateway at path; look at it from there.")
                        } else {
                            put("note", "Recorded, but with send false it stayed on the phone and was then deleted.")
                        }
                    }
                } finally {
                    result.file.delete()
                }
            }
        } finally {
            waiting.remove(key)
        }
    }

    companion object {
        /** Android's consent, the start of the service and the file being written, on top of the recording. */
        private const val SETTLE_S = 60

        internal val waiting = ConcurrentHashMap<String, CompletableDeferred<Tools3Recording>>()
    }
}

/** Asks Android's screen-capture consent, then hands the answer to [Tools3ScreenRecordService]. Draws nothing. */
class Tools3ScreenConsentActivity : Activity() {
    private var key: String? = null
    private var seconds = 10

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        key = intent.getStringExtra(EXTRA_KEY)
        seconds = intent.getIntExtra(EXTRA_SECONDS, 10)
        val projections = getSystemService(MediaProjectionManager::class.java)
        if (key == null || projections == null || savedInstanceState != null) {
            finish()
            return
        }
        @Suppress("DEPRECATION") // One result, from a screen with nothing of its own: the plain way.
        startActivityForResult(projections.createScreenCaptureIntent(), REQUEST)
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        @Suppress("DEPRECATION")
        super.onActivityResult(requestCode, resultCode, data)
        val k = key
        if (requestCode == REQUEST && k != null) {
            if (resultCode == RESULT_OK && data != null) {
                ContextCompat.startForegroundService(
                    this,
                    Intent(this, Tools3ScreenRecordService::class.java)
                        .putExtra(EXTRA_KEY, k).putExtra(EXTRA_SECONDS, seconds)
                        .putExtra(EXTRA_RESULT, resultCode).putExtra(EXTRA_DATA, data),
                )
            } else {
                Tools3ScreenRecord.waiting[k]?.complete(Tools3Recording.Cancelled)
            }
        }
        finish()
    }

    companion object {
        private const val REQUEST = 4_301
        internal const val EXTRA_KEY = "pt3_screen_key"
        internal const val EXTRA_SECONDS = "pt3_screen_seconds"
        internal const val EXTRA_RESULT = "pt3_screen_result"
        internal const val EXTRA_DATA = "pt3_screen_data"

        fun intent(context: Context, key: String, seconds: Int): Intent = Intent(context, Tools3ScreenConsentActivity::class.java)
            .putExtra(EXTRA_KEY, key).putExtra(EXTRA_SECONDS, seconds).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }
}

/** Records the screen for the seconds asked, with a notification up the whole time, then stops itself. */
class Tools3ScreenRecordService : Service() {
    private val main = Handler(Looper.getMainLooper())
    private var projection: MediaProjection? = null
    private var display: VirtualDisplay? = null
    private var recorder: MediaRecorder? = null
    private var key: String? = null
    private var file: File? = null
    private var width = 0
    private var height = 0
    private var seconds = 0
    private var started = 0L

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val k = intent?.getStringExtra(Tools3ScreenConsentActivity.EXTRA_KEY)
        @Suppress("DEPRECATION")
        val data = intent?.getParcelableExtra<Intent>(Tools3ScreenConsentActivity.EXTRA_DATA)
        if (k == null || data == null || key != null) {
            stopSelf(startId)
            return START_NOT_STICKY
        }
        key = k
        seconds = intent.getIntExtra(Tools3ScreenConsentActivity.EXTRA_SECONDS, 10)
        // In the foreground before the projection is taken: Android requires it.
        ServiceCompat.startForeground(
            this, NOTIFICATION_ID, notification(),
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION else 0,
        )
        try {
            start(intent.getIntExtra(Tools3ScreenConsentActivity.EXTRA_RESULT, 0), data)
            main.postDelayed({ finish(null) }, seconds * 1000L)
        } catch (e: Exception) {
            finish(e.message ?: e::class.simpleName)
        }
        return START_NOT_STICKY
    }

    private fun start(resultCode: Int, data: Intent) {
        val projections = getSystemService(MediaProjectionManager::class.java) ?: error("No screen capture on this phone.")
        val p = projections.getMediaProjection(resultCode, data) ?: error("Android didn't hand over the screen.")
        projection = p
        p.registerCallback(object : MediaProjection.Callback() {
            override fun onStop() {
                main.post { finish(null) }
            }
        }, main)
        val metrics = resources.displayMetrics
        // At most 720 pixels wide, as an even size the encoder takes.
        val scale = minOf(1.0, MAX_WIDTH.toDouble() / metrics.widthPixels)
        width = ((metrics.widthPixels * scale).toInt() / 2) * 2
        height = ((metrics.heightPixels * scale).toInt() / 2) * 2
        val out = File.createTempFile("pt3-screen", ".mp4", cacheDir)
        file = out
        val r = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) MediaRecorder(this) else {
            @Suppress("DEPRECATION") MediaRecorder()
        }
        recorder = r
        r.setVideoSource(MediaRecorder.VideoSource.SURFACE)
        r.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
        r.setVideoEncoder(MediaRecorder.VideoEncoder.H264)
        r.setVideoSize(width, height)
        r.setVideoFrameRate(FPS)
        r.setVideoEncodingBitRate(BITRATE)
        r.setOutputFile(out.absolutePath)
        r.prepare()
        display = p.createVirtualDisplay(
            "Kyllene screen recording", width, height, metrics.densityDpi,
            DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR, r.surface, null, null,
        )
        r.start()
        started = System.currentTimeMillis()
    }

    /** Stops everything once, and tells the tool how it went ([error] null: saved). */
    private fun finish(error: String?) {
        val k = key ?: return
        key = null
        main.removeCallbacksAndMessages(null)
        val stopped = runCatching { recorder?.stop() }.isSuccess && recorder != null
        runCatching { recorder?.release() }
        runCatching { display?.release() }
        runCatching { projection?.stop() }
        recorder = null
        display = null
        projection = null
        val out = file
        val result = when {
            error != null -> Tools3Recording.Failed("The screen recording failed: $error")
            !stopped || out == null || out.length() == 0L -> Tools3Recording.Failed("The screen recording came out empty.")
            else -> Tools3Recording.Saved(out, ((System.currentTimeMillis() - started) / 1000).toInt().coerceAtLeast(1), width, height)
        }
        if (result !is Tools3Recording.Saved) out?.delete()
        // Nobody waits any more (the agent gave up): the file isn't kept.
        if (Tools3ScreenRecord.waiting[k]?.complete(result) != true && result is Tools3Recording.Saved) result.file.delete()
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    override fun onDestroy() {
        finish("Android stopped it.")
        super.onDestroy()
    }

    private fun notification(): Notification {
        val manager = getSystemService(NotificationManager::class.java)
        manager?.createNotificationChannel(
            NotificationChannel(CHANNEL, getString(R.string.pt3_screenrec_channel), NotificationManager.IMPORTANCE_LOW),
        )
        return NotificationCompat.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_notification)
            .setColor(ContextCompat.getColor(this, R.color.notification_accent))
            .setContentTitle(getString(R.string.pt3_screenrec_recording))
            .setContentText(getString(R.string.pt3_screenrec_recording_detail, seconds))
            .setOngoing(true)
            .setCategory(NotificationCompat.CATEGORY_STATUS)
            .build()
    }

    private companion object {
        const val CHANNEL = "pt3_screen_recording"
        const val NOTIFICATION_ID = 0x7033
        const val MAX_WIDTH = 720
        const val FPS = 30
        const val BITRATE = 4_000_000
    }
}

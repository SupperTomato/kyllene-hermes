package dev.hermeskotlin.android.phonetools4

import android.Manifest
import android.annotation.SuppressLint
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.ImageFormat
import android.hardware.camera2.CameraCaptureSession
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraDevice
import android.hardware.camera2.CameraManager
import android.hardware.camera2.CaptureRequest
import android.media.ImageReader
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.HandlerThread
import android.util.Size
import android.view.WindowManager
import android.widget.FrameLayout
import androidx.core.content.ContextCompat
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import kotlin.coroutines.resume

/** What a capture screen did: the photos it saved, and why any camera gave none. */
data class TheftCaptureResult(val photos: List<File>, val problems: List<String>, val audioStarted: Boolean)

/**
 * Anti-theft's capture screen (round 4, phonetools4 [R4-1-27]): Android lets an app use the camera, and start a
 * microphone service, only while one of its screens shows, so this opens for a moment, black and over the lock screen,
 * takes a photo with each camera asked for (no preview, no sound of its own), starts the ambient-audio service when
 * asked, and closes. Started only by [AntiTheftTools], once the user armed anti-theft and the agent gave the code; the
 * tool posts the notification that says it happened. Not exported.
 */
class TheftCaptureActivity : Activity() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var key: String? = null
    private var done = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
            setShowWhenLocked(true)
            setTurnScreenOn(true)
        } else {
            @Suppress("DEPRECATION")
            window.addFlags(WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED or WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON)
        }
        setContentView(FrameLayout(this).apply { setBackgroundColor(Color.BLACK) })
        key = intent.getStringExtra(EXTRA_KEY)
        val cameras = intent.getBooleanArrayExtra(EXTRA_CAMERAS) ?: BooleanArray(0)
        val audioSeconds = intent.getIntExtra(EXTRA_AUDIO_SECONDS, 0)
        scope.launch {
            val photos = mutableListOf<File>()
            val problems = mutableListOf<String>()
            for (front in cameras) {
                val outcome = runCatching { capture(front) }.getOrElse { Result.failure(it) }
                outcome.onSuccess { photos += it }.onFailure { problems += (if (front) "front: " else "back: ") + (it.message ?: it::class.simpleName) }
            }
            val audio = audioSeconds > 0 && runCatching { TheftAudioService.start(this@TheftCaptureActivity, audioSeconds) }.isSuccess
            finishWith(TheftCaptureResult(photos, problems, audio))
        }
    }

    private fun finishWith(result: TheftCaptureResult) {
        if (done) return
        done = true
        key?.let { waiting.remove(it)?.complete(result) }
        finish()
    }

    override fun onDestroy() {
        scope.cancel()
        finishWith(TheftCaptureResult(emptyList(), listOf("The capture screen closed early."), audioStarted = false))
        super.onDestroy()
    }

    /** One photo with the front or back camera, saved in anti-theft's own folder; the reason as a failure. */
    @SuppressLint("MissingPermission") // Checked first.
    private suspend fun capture(front: Boolean): Result<File> {
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED) {
            return Result.failure(IllegalStateException("Luna may not use the camera."))
        }
        val manager = getSystemService(CameraManager::class.java) ?: return Result.failure(IllegalStateException("no camera service"))
        val facing = if (front) CameraCharacteristics.LENS_FACING_FRONT else CameraCharacteristics.LENS_FACING_BACK
        val id = manager.cameraIdList.firstOrNull { manager.getCameraCharacteristics(it).get(CameraCharacteristics.LENS_FACING) == facing }
            ?: return Result.failure(IllegalStateException("the phone has no such camera"))
        val traits = manager.getCameraCharacteristics(id)
        val size = pickSize(traits.get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP)?.getOutputSizes(ImageFormat.JPEG).orEmpty().toList())
            ?: return Result.failure(IllegalStateException("no picture size"))
        val thread = HandlerThread("ptl4-capture").apply { start() }
        val handler = Handler(thread.looper)
        val jpeg = ImageReader.newInstance(size.width, size.height, ImageFormat.JPEG, 2)
        // Frames for the exposure to settle on, read and dropped at once.
        val settle = ImageReader.newInstance(640, 480, ImageFormat.YUV_420_888, 3).apply {
            setOnImageAvailableListener({ r -> r.acquireLatestImage()?.close() }, handler)
        }
        var device: CameraDevice? = null
        try {
            device = withTimeoutOrNull(OPEN_MS) { open(manager, id, handler) } ?: return Result.failure(IllegalStateException("the camera didn't open"))
            val session = withTimeoutOrNull(OPEN_MS) { session(device, listOf(settle.surface, jpeg.surface), handler) }
                ?: return Result.failure(IllegalStateException("the camera didn't start"))
            val preview = device.createCaptureRequest(CameraDevice.TEMPLATE_PREVIEW).apply {
                addTarget(settle.surface)
                set(CaptureRequest.CONTROL_MODE, CaptureRequest.CONTROL_MODE_AUTO)
                set(CaptureRequest.CONTROL_AE_MODE, CaptureRequest.CONTROL_AE_MODE_ON)
            }.build()
            session.setRepeatingRequest(preview, null, handler)
            delay(SETTLE_MS)
            val shot = CompletableDeferred<ByteArray>()
            jpeg.setOnImageAvailableListener({ r ->
                r.acquireLatestImage()?.use { image ->
                    val buffer = image.planes[0].buffer
                    shot.complete(ByteArray(buffer.remaining()).also(buffer::get))
                }
            }, handler)
            val still = device.createCaptureRequest(CameraDevice.TEMPLATE_STILL_CAPTURE).apply {
                addTarget(jpeg.surface)
                set(CaptureRequest.CONTROL_AE_MODE, CaptureRequest.CONTROL_AE_MODE_ON)
                set(CaptureRequest.JPEG_ORIENTATION, traits.get(CameraCharacteristics.SENSOR_ORIENTATION) ?: 0)
                set(CaptureRequest.JPEG_QUALITY, 85.toByte())
            }.build()
            session.capture(still, null, handler)
            val bytes = withTimeoutOrNull(SHOT_MS) { shot.await() } ?: return Result.failure(IllegalStateException("no picture came"))
            return Result.success(TheftFiles.save(this, if (front) "front" else "back", "jpg", bytes))
        } finally {
            runCatching { device?.close() }
            jpeg.close()
            settle.close()
            thread.quitSafely()
        }
    }

    /** The largest picture up to about 2 megapixels: enough to see a face, small to keep. */
    private fun pickSize(sizes: List<Size>): Size? =
        sizes.filter { it.width * it.height <= MAX_PIXELS }.maxByOrNull { it.width * it.height } ?: sizes.minByOrNull { it.width * it.height }

    @SuppressLint("MissingPermission")
    private suspend fun open(manager: CameraManager, id: String, handler: Handler): CameraDevice? = suspendCancellableCoroutine { cont ->
        manager.openCamera(id, object : CameraDevice.StateCallback() {
            override fun onOpened(camera: CameraDevice) = if (cont.isActive) cont.resume(camera) else camera.close()
            override fun onDisconnected(camera: CameraDevice) {
                camera.close()
                if (cont.isActive) cont.resume(null)
            }
            override fun onError(camera: CameraDevice, error: Int) {
                camera.close()
                if (cont.isActive) cont.resume(null)
            }
        }, handler)
    }

    @Suppress("DEPRECATION") // The list form works on every Android Luna runs on.
    private suspend fun session(device: CameraDevice, surfaces: List<android.view.Surface>, handler: Handler): CameraCaptureSession? =
        suspendCancellableCoroutine { cont ->
            device.createCaptureSession(surfaces, object : CameraCaptureSession.StateCallback() {
                override fun onConfigured(session: CameraCaptureSession) = cont.resume(session)
                override fun onConfigureFailed(session: CameraCaptureSession) = cont.resume(null)
            }, handler)
        }

    companion object {
        val waiting = ConcurrentHashMap<String, CompletableDeferred<TheftCaptureResult>>()
        private const val EXTRA_KEY = "key"
        private const val EXTRA_CAMERAS = "cameras"
        private const val EXTRA_AUDIO_SECONDS = "audio_seconds"
        private const val OPEN_MS = 4_000L
        private const val SETTLE_MS = 1_200L
        private const val SHOT_MS = 5_000L
        private const val MAX_PIXELS = 2_100_000

        /** [cameras]: true for the front one, false for the back, in order. */
        fun intent(context: Context, key: String, cameras: List<Boolean>, audioSeconds: Int): Intent =
            Intent(context, TheftCaptureActivity::class.java)
                .putExtra(EXTRA_KEY, key)
                .putExtra(EXTRA_CAMERAS, cameras.toBooleanArray())
                .putExtra(EXTRA_AUDIO_SECONDS, audioSeconds)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_NO_ANIMATION or Intent.FLAG_ACTIVITY_EXCLUDE_FROM_RECENTS)
    }
}

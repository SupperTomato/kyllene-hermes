package dev.hermeskotlin.android.phone

import android.Manifest
import android.annotation.SuppressLint
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.ImageFormat
import android.graphics.SurfaceTexture
import android.hardware.camera2.CameraCaptureSession
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraDevice
import android.hardware.camera2.CameraManager
import android.hardware.camera2.CaptureRequest
import android.media.ImageReader
import android.media.MediaRecorder
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.HandlerThread
import android.os.Looper
import android.util.Size
import android.util.TypedValue
import android.view.Gravity
import android.view.OrientationEventListener
import android.view.Surface
import android.view.TextureView
import android.view.WindowManager
import android.widget.Button
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.content.ContextCompat
import dev.hermeskotlin.android.R
import kotlinx.coroutines.CompletableDeferred
import java.util.concurrent.ConcurrentHashMap

/** What the capture screen made, or why not. */
internal sealed interface CameraOutcome {
    data class Saved(val uri: Uri, val shownAt: String, val mime: String, val sizeBytes: Long, val width: Int, val height: Int, val durationMs: Long?) : CameraOutcome

    data class Failed(val why: String) : CameraOutcome

    data object Cancelled : CameraOutcome
}

/**
 * The capture screen `phone_camera` opens: what the camera sees, a countdown in large numbers and Cancel, then a photo
 * or a video of a few seconds (with its own Stop), saved to the gallery. Camera2 only, no library. Closing it, Back, or
 * leaving it cancels whatever hasn't been taken yet.
 */
class PhoneCameraActivity : Activity() {

    private lateinit var preview: TextureView
    private lateinit var count: TextView
    private lateinit var note: TextView
    private lateinit var cancel: Button

    private val main = Handler(Looper.getMainLooper())
    private var thread: HandlerThread? = null
    private var background: Handler? = null
    private var camera: CameraDevice? = null
    private var session: CameraCaptureSession? = null
    private var reader: ImageReader? = null
    private var recorder: MediaRecorder? = null
    private var file: PhoneMediaFile? = null
    private var orientation: OrientationEventListener? = null
    private var deviceDegrees = 0
    private var finished = false
    private var recordingStarted = 0L

    private lateinit var key: String
    private var video = false
    private var front = false
    private var countdown = 3
    private var videoSeconds = 10
    private var cameraId: String? = null
    private var sensorDegrees = 90
    private var previewSize = Size(1280, 720)
    private var captureSize = Size(1920, 1080)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        key = intent.getStringExtra(EXTRA_KEY) ?: return finish()
        // Started again after the process died: whoever waited is gone.
        if (savedInstanceState != null || waiting[key] == null) return finish()
        video = intent.getBooleanExtra(EXTRA_VIDEO, false)
        front = intent.getBooleanExtra(EXTRA_FRONT, false)
        countdown = intent.getIntExtra(EXTRA_COUNTDOWN, 3)
        videoSeconds = intent.getIntExtra(EXTRA_SECONDS, 10)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        buildViews()
        if (checkSelfPermission(Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED) {
            return done(CameraOutcome.Failed("Kyllene may not use the camera; the user can allow it in Settings › Phone tools."))
        }
        thread = HandlerThread("phone-camera").also { it.start() }
        background = Handler(thread!!.looper)
        orientation = object : OrientationEventListener(this) {
            override fun onOrientationChanged(degrees: Int) {
                if (degrees != ORIENTATION_UNKNOWN) deviceDegrees = ((degrees + 45) / 90 * 90) % 360
            }
        }.also { if (it.canDetectOrientation()) it.enable() }
        if (!pickCamera()) return done(CameraOutcome.Failed(if (front) "The phone has no front camera." else "The phone has no back camera."))
        if (preview.isAvailable) {
            open()
        } else {
            preview.surfaceTextureListener = object : TextureView.SurfaceTextureListener {
                override fun onSurfaceTextureAvailable(texture: SurfaceTexture, width: Int, height: Int) = open()
                override fun onSurfaceTextureSizeChanged(texture: SurfaceTexture, width: Int, height: Int) = Unit
                override fun onSurfaceTextureDestroyed(texture: SurfaceTexture) = true
                override fun onSurfaceTextureUpdated(texture: SurfaceTexture) = Unit
            }
        }
    }

    private fun buildViews() {
        val root = FrameLayout(this).apply { setBackgroundColor(Color.BLACK) }
        preview = TextureView(this)
        root.addView(preview, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.CENTER))
        count = TextView(this).apply {
            setTextColor(Color.WHITE)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 96f)
            setShadowLayer(12f, 0f, 0f, Color.BLACK)
            gravity = Gravity.CENTER
        }
        root.addView(count, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))
        val bottom = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            val pad = (24 * resources.displayMetrics.density).toInt()
            setPadding(pad, pad, pad, pad * 2)
        }
        note = TextView(this).apply {
            setTextColor(Color.WHITE)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
            setShadowLayer(8f, 0f, 0f, Color.BLACK)
            gravity = Gravity.CENTER
            text = getString(if (video) R.string.pt2_camera_note_video else R.string.pt2_camera_note_photo)
        }
        bottom.addView(note)
        cancel = Button(this).apply {
            text = getString(R.string.pt2_camera_cancel)
            setOnClickListener { onCancel() }
        }
        bottom.addView(cancel)
        root.addView(bottom, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM))
        setContentView(root)
    }

    private fun pickCamera(): Boolean {
        val manager = getSystemService(CameraManager::class.java) ?: return false
        val wanted = if (front) CameraCharacteristics.LENS_FACING_FRONT else CameraCharacteristics.LENS_FACING_BACK
        val id = runCatching { manager.cameraIdList.firstOrNull { manager.getCameraCharacteristics(it).get(CameraCharacteristics.LENS_FACING) == wanted } }
            .getOrNull() ?: return false
        val chars = manager.getCameraCharacteristics(id)
        val map = chars.get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP) ?: return false
        sensorDegrees = chars.get(CameraCharacteristics.SENSOR_ORIENTATION) ?: 90
        captureSize = if (video) {
            map.getOutputSizes(MediaRecorder::class.java).orEmpty().filter { it.width <= 1920 && it.height <= 1080 }
                .maxByOrNull { it.width * it.height } ?: return false
        } else {
            map.getOutputSizes(ImageFormat.JPEG).orEmpty().maxByOrNull { it.width * it.height } ?: return false
        }
        // The preview in the capture's shape, small enough to draw smoothly.
        val ratio = captureSize.width.toFloat() / captureSize.height
        previewSize = map.getOutputSizes(SurfaceTexture::class.java).orEmpty()
            .filter { it.width <= 1920 && it.height <= 1080 && kotlin.math.abs(it.width.toFloat() / it.height - ratio) < 0.05f }
            .maxByOrNull { it.width * it.height }
            ?: map.getOutputSizes(SurfaceTexture::class.java).orEmpty().filter { it.width <= 1920 }.maxByOrNull { it.width * it.height }
            ?: return false
        cameraId = id
        // Upright on a phone held upright: the long side of the picture runs along the screen's height.
        preview.post {
            val width = preview.width.takeIf { it > 0 } ?: resources.displayMetrics.widthPixels
            preview.layoutParams = preview.layoutParams.apply { height = width * previewSize.width / previewSize.height }
        }
        return true
    }

    @SuppressLint("MissingPermission") // Checked in onCreate.
    private fun open() {
        val manager = getSystemService(CameraManager::class.java) ?: return done(CameraOutcome.Failed("The phone has no camera service."))
        val id = cameraId ?: return
        try {
            manager.openCamera(id, object : CameraDevice.StateCallback() {
                override fun onOpened(device: CameraDevice) {
                    if (finished) return device.close()
                    main.post {
                        if (finished) {
                            device.close()
                        } else {
                            camera = device
                            startPreview(emptyList()) { main.post { countDown(countdown) } }
                        }
                    }
                }

                override fun onDisconnected(device: CameraDevice) {
                    device.close()
                    main.post { done(CameraOutcome.Failed("Another app took the camera.")) }
                }

                override fun onError(device: CameraDevice, error: Int) {
                    device.close()
                    main.post { done(CameraOutcome.Failed("The camera didn't open (error $error).")) }
                }
            }, background)
        } catch (e: Exception) {
            done(CameraOutcome.Failed("The camera didn't open: ${e.message ?: e.javaClass.simpleName}"))
        }
    }

    /** A session drawing the preview, and [extra] surfaces too; [ready] once it runs. */
    private fun startPreview(extra: List<Surface>, record: Boolean = false, ready: () -> Unit) {
        val device = camera ?: return
        val texture = preview.surfaceTexture ?: return done(CameraOutcome.Failed("The preview went away."))
        texture.setDefaultBufferSize(previewSize.width, previewSize.height)
        val shown = Surface(texture)
        if (!video && reader == null) {
            reader = ImageReader.newInstance(captureSize.width, captureSize.height, ImageFormat.JPEG, 2)
        }
        val targets = listOf(shown) + extra + listOfNotNull(reader?.surface?.takeIf { !video })
        session?.close()
        @Suppress("DEPRECATION") // The list form works on every Android Kyllene runs on.
        device.createCaptureSession(targets, object : CameraCaptureSession.StateCallback() {
            override fun onConfigured(configured: CameraCaptureSession) {
                if (finished) return configured.close()
                session = configured
                try {
                    val request = device.createCaptureRequest(if (record) CameraDevice.TEMPLATE_RECORD else CameraDevice.TEMPLATE_PREVIEW).apply {
                        addTarget(shown)
                        extra.forEach(::addTarget)
                        set(CaptureRequest.CONTROL_MODE, CaptureRequest.CONTROL_MODE_AUTO)
                    }
                    configured.setRepeatingRequest(request.build(), null, background)
                    ready()
                } catch (e: Exception) {
                    main.post { done(CameraOutcome.Failed("The camera stopped: ${e.message ?: e.javaClass.simpleName}")) }
                }
            }

            override fun onConfigureFailed(failed: CameraCaptureSession) {
                main.post { done(CameraOutcome.Failed("The camera couldn't be set up.")) }
            }
        }, background)
    }

    private fun countDown(left: Int) {
        if (finished) return
        if (left <= 0) {
            count.text = ""
            if (video) startVideo() else takePhoto()
            return
        }
        count.text = left.toString()
        main.postDelayed({ countDown(left - 1) }, 1_000)
    }

    /** Clockwise degrees the picture is turned for the way the phone is held now. */
    private fun captureDegrees(): Int = if (front) (sensorDegrees - deviceDegrees + 360) % 360 else (sensorDegrees + deviceDegrees) % 360

    private fun takePhoto() {
        val device = camera ?: return
        val reader = reader ?: return
        val session = session ?: return
        cancel.isEnabled = false
        note.text = getString(R.string.pt2_camera_taking)
        reader.setOnImageAvailableListener({ r ->
            val image = runCatching { r.acquireLatestImage() }.getOrNull() ?: return@setOnImageAvailableListener
            val bytes = try {
                val buffer = image.planes[0].buffer
                ByteArray(buffer.remaining()).also(buffer::get)
            } finally {
                image.close()
            }
            val saved = runCatching {
                val out = PhoneMediaFile.create(this, PhoneMediaFile.Kind.Photo, "image/jpeg")
                try {
                    java.io.FileOutputStream(out.descriptor.fileDescriptor).use { it.write(bytes) }
                } catch (e: Exception) {
                    out.discard(this)
                    throw e
                }
                val size = out.publish(this)
                val turned = captureDegrees() % 180 != 0
                CameraOutcome.Saved(
                    out.uri, out.shownAt, "image/jpeg", size,
                    if (turned) captureSize.height else captureSize.width,
                    if (turned) captureSize.width else captureSize.height,
                    null,
                )
            }.getOrElse { CameraOutcome.Failed("The photo couldn't be saved: ${it.message ?: it.javaClass.simpleName}") }
            main.post { done(saved) }
        }, background)
        try {
            val request = device.createCaptureRequest(CameraDevice.TEMPLATE_STILL_CAPTURE).apply {
                addTarget(reader.surface)
                set(CaptureRequest.CONTROL_MODE, CaptureRequest.CONTROL_MODE_AUTO)
                set(CaptureRequest.JPEG_ORIENTATION, captureDegrees())
                set(CaptureRequest.JPEG_QUALITY, 92.toByte())
            }
            session.capture(request.build(), null, background)
        } catch (e: Exception) {
            done(CameraOutcome.Failed("The photo wasn't taken: ${e.message ?: e.javaClass.simpleName}"))
        }
    }

    private fun startVideo() {
        val out = try {
            PhoneMediaFile.create(this, PhoneMediaFile.Kind.Video, "video/mp4")
        } catch (e: Exception) {
            return done(CameraOutcome.Failed("The video couldn't be saved: ${e.message ?: e.javaClass.simpleName}"))
        }
        file = out
        val sound = ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
        val made = try {
            @Suppress("DEPRECATION")
            (if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) MediaRecorder(this) else MediaRecorder()).apply {
                if (sound) setAudioSource(MediaRecorder.AudioSource.CAMCORDER)
                setVideoSource(MediaRecorder.VideoSource.SURFACE)
                setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
                setOutputFile(out.descriptor.fileDescriptor)
                setVideoEncodingBitRate(VIDEO_BIT_RATE)
                setVideoFrameRate(30)
                setVideoSize(captureSize.width, captureSize.height)
                setVideoEncoder(MediaRecorder.VideoEncoder.H264)
                if (sound) setAudioEncoder(MediaRecorder.AudioEncoder.AAC)
                setOrientationHint(captureDegrees())
                prepare()
            }
        } catch (e: Exception) {
            out.discard(this)
            file = null
            return done(CameraOutcome.Failed("The video couldn't start: ${e.message ?: e.javaClass.simpleName}"))
        }
        recorder = made
        startPreview(listOf(made.surface), record = true) {
            main.post {
                if (finished) return@post
                try {
                    made.start()
                } catch (e: Exception) {
                    return@post done(CameraOutcome.Failed("The video couldn't start: ${e.message ?: e.javaClass.simpleName}"))
                }
                recordingStarted = System.currentTimeMillis()
                cancel.text = getString(R.string.pt2_camera_stop)
                tick(videoSeconds)
            }
        }
    }

    private fun tick(left: Int) {
        if (finished || recorder == null) return
        if (left <= 0) return stopVideo()
        note.text = getString(R.string.pt2_camera_recording, left)
        main.postDelayed({ tick(left - 1) }, 1_000)
    }

    private fun stopVideo() {
        val made = recorder ?: return
        val out = file ?: return
        recorder = null
        file = null
        val ok = runCatching { made.stop() }.isSuccess
        made.release()
        val duration = System.currentTimeMillis() - recordingStarted
        if (!ok) {
            out.discard(this)
            return done(CameraOutcome.Failed("The video was too short to keep."))
        }
        val size = out.publish(this)
        val turned = captureDegrees() % 180 != 0
        done(
            CameraOutcome.Saved(
                out.uri, out.shownAt, "video/mp4", size,
                if (turned) captureSize.height else captureSize.width,
                if (turned) captureSize.width else captureSize.height,
                duration,
            ),
        )
    }

    /** Cancel before anything is taken; Stop once a video runs, which keeps what was filmed. */
    private fun onCancel() {
        if (recorder != null && recordingStarted > 0) stopVideo() else done(CameraOutcome.Cancelled)
    }

    @Suppress("OVERRIDE_DEPRECATION") // A plain Activity: Back cancels too.
    override fun onBackPressed() = onCancel()

    override fun onPause() {
        super.onPause()
        // Out of sight, the camera goes to whoever is in front: a video keeps what it has, anything else is cancelled.
        if (!finished) onCancel()
    }

    override fun onDestroy() {
        if (!finished) done(CameraOutcome.Cancelled)
        super.onDestroy()
    }

    private fun done(outcome: CameraOutcome) {
        if (finished) return
        finished = true
        main.removeCallbacksAndMessages(null)
        orientation?.disable()
        recorder?.let { r ->
            runCatching { r.stop() }
            r.release()
            file?.discard(this)
        }
        recorder = null
        runCatching { session?.close() }
        runCatching { camera?.close() }
        runCatching { reader?.close() }
        thread?.quitSafely()
        waiting.remove(key)?.complete(outcome)
        finish()
    }

    internal companion object {
        private const val EXTRA_KEY = "camera_key"
        private const val EXTRA_VIDEO = "camera_video"
        private const val EXTRA_FRONT = "camera_front"
        private const val EXTRA_COUNTDOWN = "camera_countdown"
        private const val EXTRA_SECONDS = "camera_seconds"
        private const val VIDEO_BIT_RATE = 8_000_000

        /** Process-wide: the activity Android makes finds the waiting tool call here. */
        val waiting = ConcurrentHashMap<String, CompletableDeferred<CameraOutcome>>()

        fun intent(context: Context, key: String, video: Boolean, front: Boolean, countdown: Int, seconds: Int): Intent =
            Intent(context, PhoneCameraActivity::class.java)
                .putExtra(EXTRA_KEY, key)
                .putExtra(EXTRA_VIDEO, video)
                .putExtra(EXTRA_FRONT, front)
                .putExtra(EXTRA_COUNTDOWN, countdown)
                .putExtra(EXTRA_SECONDS, seconds)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }
}

package dev.hermeskotlin.android.wear3

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageFormat
import android.graphics.SurfaceTexture
import android.hardware.camera2.CameraCaptureSession
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraDevice
import android.hardware.camera2.CameraManager
import android.hardware.camera2.CaptureRequest
import android.media.ImageReader
import android.os.Handler
import android.os.HandlerThread
import android.util.Size
import android.view.Surface
import androidx.core.content.ContextCompat
import androidx.core.graphics.scale
import dev.hermeskotlin.ui.voice.Wear3Frame
import dev.hermeskotlin.ui.voice.Wear3FrameSource
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.delay
import kotlinx.coroutines.withTimeoutOrNull
import java.io.ByteArrayOutputStream

/**
 * The phone's back camera as the frame source of voice mode's photos (wear3): opened for one frame and closed again,
 * nothing shown and nothing kept on the phone. Only with the camera allowed, and Android lets only an app in front use
 * it; otherwise no frame. A short preview first lets the exposure settle.
 */
internal class Wear3PhoneCamera(private val context: Context) : Wear3FrameSource {

    @SuppressLint("MissingPermission")
    override suspend fun capture(): Wear3Frame? {
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED) return null
        val manager = context.getSystemService(CameraManager::class.java) ?: return null
        val id = manager.cameraIdList.firstOrNull { manager.getCameraCharacteristics(it).get(CameraCharacteristics.LENS_FACING) == CameraCharacteristics.LENS_FACING_BACK }
            ?: return null
        val sizes = manager.getCameraCharacteristics(id).get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP)?.getOutputSizes(ImageFormat.JPEG) ?: return null
        // About 1600 px on its long side: enough to read text, small to send.
        val size = sizes.filter { maxOf(it.width, it.height) <= MAX_EDGE }.maxByOrNull { it.width * it.height } ?: sizes.minByOrNull { it.width * it.height } ?: return null
        val thread = HandlerThread("wear3-camera").apply { start() }
        val handler = Handler(thread.looper)
        val reader = ImageReader.newInstance(size.width, size.height, ImageFormat.JPEG, 1)
        val preview = SurfaceTexture(0).apply { setDefaultBufferSize(PREVIEW.width, PREVIEW.height) }
        val previewSurface = Surface(preview)
        var device: CameraDevice? = null
        try {
            val opened = CompletableDeferred<CameraDevice?>()
            manager.openCamera(id, object : CameraDevice.StateCallback() {
                override fun onOpened(camera: CameraDevice) { opened.complete(camera) }
                override fun onDisconnected(camera: CameraDevice) { camera.close(); opened.complete(null) }
                override fun onError(camera: CameraDevice, error: Int) { camera.close(); opened.complete(null) }
            }, handler)
            device = withTimeoutOrNull(OPEN_MS) { opened.await() } ?: return null
            val camera = device
            val configured = CompletableDeferred<CameraCaptureSession?>()
            @Suppress("DEPRECATION")
            camera.createCaptureSession(listOf(previewSurface, reader.surface), object : CameraCaptureSession.StateCallback() {
                override fun onConfigured(session: CameraCaptureSession) { configured.complete(session) }
                override fun onConfigureFailed(session: CameraCaptureSession) { configured.complete(null) }
            }, handler)
            val session = withTimeoutOrNull(OPEN_MS) { configured.await() } ?: return null
            val warm = camera.createCaptureRequest(CameraDevice.TEMPLATE_PREVIEW).apply {
                addTarget(previewSurface)
                set(CaptureRequest.CONTROL_MODE, CaptureRequest.CONTROL_MODE_AUTO)
            }.build()
            session.setRepeatingRequest(warm, null, handler)
            delay(SETTLE_MS)
            val jpeg = CompletableDeferred<ByteArray?>()
            reader.setOnImageAvailableListener({ r ->
                val image = r.acquireLatestImage() ?: return@setOnImageAvailableListener
                val buffer = image.planes[0].buffer
                val bytes = ByteArray(buffer.remaining()).also(buffer::get)
                image.close()
                jpeg.complete(bytes)
            }, handler)
            val still = camera.createCaptureRequest(CameraDevice.TEMPLATE_STILL_CAPTURE).apply {
                addTarget(reader.surface)
                set(CaptureRequest.JPEG_QUALITY, 85.toByte())
                // Upright for a phone held up, as one is when it's pointed at something.
                manager.getCameraCharacteristics(id).get(CameraCharacteristics.SENSOR_ORIENTATION)?.let { set(CaptureRequest.JPEG_ORIENTATION, it) }
            }.build()
            session.capture(still, null, handler)
            val bytes = withTimeoutOrNull(CAPTURE_MS) { jpeg.await() } ?: return null
            return frameOf(bytes)
        } catch (_: Exception) {
            return null
        } finally {
            runCatching { device?.close() }
            runCatching { reader.close() }
            runCatching { previewSurface.release() }
            runCatching { preview.release() }
            thread.quitSafely()
        }
    }

    private fun frameOf(jpeg: ByteArray): Wear3Frame? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(jpeg, 0, jpeg.size, bounds)
        val sample = (maxOf(bounds.outWidth, bounds.outHeight) / 256).coerceAtLeast(1)
        val small = BitmapFactory.decodeByteArray(jpeg, 0, jpeg.size, BitmapFactory.Options().apply { inSampleSize = sample }) ?: return null
        val side = Wear3Frame.SIGNATURE_SIDE
        val grid = small.scale(side, side)
        val luma = IntArray(side * side) { i ->
            val p = grid.getPixel(i % side, i / side)
            ((p shr 16 and 0xFF) * 299 + (p shr 8 and 0xFF) * 587 + (p and 0xFF) * 114) / 1000
        }
        val thumbnail = ByteArrayOutputStream().use { out ->
            small.compress(Bitmap.CompressFormat.JPEG, 70, out)
            out.toByteArray()
        }
        return Wear3Frame(jpeg, luma, thumbnail)
    }

    private companion object {
        const val MAX_EDGE = 1_600
        val PREVIEW = Size(640, 480)
        const val OPEN_MS = 3_000L
        const val SETTLE_MS = 500L
        const val CAPTURE_MS = 3_000L
    }
}

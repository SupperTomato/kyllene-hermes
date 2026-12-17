package dev.hermeskotlin.android.wake

import android.Manifest
import android.annotation.SuppressLint
import android.app.Application
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.ImageFormat
import android.graphics.Matrix
import android.hardware.camera2.CameraCaptureSession
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraDevice
import android.hardware.camera2.CameraManager
import android.media.FaceDetector
import android.media.ImageReader
import android.os.Handler
import android.os.HandlerThread
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import androidx.core.content.ContextCompat
import dev.hermeskotlin.core.voice.handsfree.FacePresence
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume

/**
 * Look to talk's camera (R3-7-2): the front camera at a low resolution, a frame looked at a few times a second for a
 * face with Android's own face finder ([FaceDetector], on the phone, no model to download, in every flavour), and
 * [onLook] when someone looks at the phone after not looking ([FacePresence]). Frames are only read here, never kept,
 * shown or sent; the camera is open only while [watch] runs, and Android's camera indicator shows it. Written fresh
 * after M.U.S.E's CameraXFaceAttentionDetector (MIT), without CameraX or ML Kit.
 */
internal class LookToTalk(private val app: Application) {
    private val cameras = app.getSystemService(CameraManager::class.java)

    fun cameraAllowed(): Boolean = ContextCompat.checkSelfPermission(app, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED

    /** Watches until cancelled; [onLook] on the main thread. Returns at once without a front camera or the permission. */
    @SuppressLint("MissingPermission")
    suspend fun watch(onLook: () -> Unit) {
        if (!cameraAllowed()) return
        val manager = cameras ?: return
        val id = runCatching {
            manager.cameraIdList.firstOrNull { manager.getCameraCharacteristics(it).get(CameraCharacteristics.LENS_FACING) == CameraCharacteristics.LENS_FACING_FRONT }
        }.getOrNull() ?: return
        val rotation = runCatching { manager.getCameraCharacteristics(id).get(CameraCharacteristics.SENSOR_ORIENTATION) }.getOrNull() ?: 270
        val thread = HandlerThread("LookToTalk").apply { start() }
        val handler = Handler(thread.looper)
        val main = Handler(Looper.getMainLooper())
        val reader = ImageReader.newInstance(WIDTH, HEIGHT, ImageFormat.YUV_420_888, 2)
        val presence = FacePresence()
        var lastLook = 0L
        reader.setOnImageAvailableListener({ source ->
            val image = runCatching { source.acquireLatestImage() }.getOrNull() ?: return@setOnImageAvailableListener
            try {
                val now = SystemClock.elapsedRealtime()
                if (now - lastLook < EVERY_MS) return@setOnImageAvailableListener
                lastLook = now
                val plane = image.planes[0]
                val face = faceIn(plane.buffer, plane.rowStride, image.width, image.height, rotation)
                if (presence.frame(face)) main.post(onLook)
            } catch (e: Exception) {
                Log.w(TAG, "A camera frame couldn't be read", e)
            } finally {
                image.close()
            }
        }, handler)
        var device: CameraDevice? = null
        try {
            device = suspendCancellableCoroutine { continuation ->
                runCatching {
                    manager.openCamera(id, object : CameraDevice.StateCallback() {
                        override fun onOpened(camera: CameraDevice) {
                            if (continuation.isActive) continuation.resume(camera) else camera.close()
                        }
                        override fun onDisconnected(camera: CameraDevice) {
                            camera.close()
                            if (continuation.isActive) continuation.resume(null)
                        }
                        override fun onError(camera: CameraDevice, error: Int) {
                            camera.close()
                            if (continuation.isActive) continuation.resume(null)
                        }
                    }, handler)
                }.onFailure { if (continuation.isActive) continuation.resume(null) }
            } ?: return
            val camera = device
            @Suppress("DEPRECATION") // The list form runs on every Android Kyllene does.
            camera.createCaptureSession(listOf(reader.surface), object : CameraCaptureSession.StateCallback() {
                override fun onConfigured(session: CameraCaptureSession) {
                    runCatching {
                        val request = camera.createCaptureRequest(CameraDevice.TEMPLATE_PREVIEW).apply { addTarget(reader.surface) }.build()
                        session.setRepeatingRequest(request, null, handler)
                    }.onFailure { Log.w(TAG, "The camera wouldn't start", it) }
                }
                override fun onConfigureFailed(session: CameraCaptureSession) {
                    Log.w(TAG, "The camera wouldn't start")
                }
            }, handler)
            awaitCancellation()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "Look to talk's camera failed", e)
        } finally {
            runCatching { device?.close() }
            reader.close()
            thread.quitSafely()
        }
    }

    /** Whether the frame's light ([luma], a YUV frame's first plane) shows a face, upright as the sensor turns it. */
    private fun faceIn(luma: java.nio.ByteBuffer, rowStride: Int, width: Int, height: Int, rotation: Int): Boolean {
        val pixels = IntArray(width * height)
        for (y in 0 until height) {
            val row = y * rowStride
            for (x in 0 until width) {
                val v = luma.get(row + x).toInt() and 0xFF
                pixels[y * width + x] = (0xFF shl 24) or (v shl 16) or (v shl 8) or v
            }
        }
        var bitmap = Bitmap.createBitmap(pixels, width, height, Bitmap.Config.ARGB_8888)
        if (rotation % 360 != 0) {
            val turned = Bitmap.createBitmap(bitmap, 0, 0, width, height, Matrix().apply { postRotate(rotation.toFloat()) }, false)
            bitmap.recycle()
            bitmap = turned
        }
        // The face finder takes RGB 565 with an even width.
        val even = bitmap.width and 1.inv()
        val rgb = bitmap.copy(Bitmap.Config.RGB_565, false)
        bitmap.recycle()
        return try {
            val faces = arrayOfNulls<FaceDetector.Face>(1)
            val found = FaceDetector(even, rgb.height, 1).findFaces(if (rgb.width == even) rgb else Bitmap.createBitmap(rgb, 0, 0, even, rgb.height), faces)
            found > 0 && (faces[0]?.confidence() ?: 0f) >= FaceDetector.Face.CONFIDENCE_THRESHOLD
        } finally {
            rgb.recycle()
        }
    }

    private companion object {
        const val TAG = "LookToTalk"
        const val WIDTH = 320
        const val HEIGHT = 240
        /** A frame looked at this often: about three a second, enough to notice a glance. */
        const val EVERY_MS = 330L
    }
}

package dev.hermeskotlin.android.appearance3

import android.app.KeyguardManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ServiceInfo
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.Rect
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import androidx.core.content.ContextCompat
import dev.hermeskotlin.android.HeraldActivity
import dev.hermeskotlin.android.R
import dev.hermeskotlin.android.notify.AppVisibility
import dev.hermeskotlin.core.appearance3.Appearance3AgentPulse
import dev.hermeskotlin.core.appearance3.Appearance3Pulse
import dev.hermeskotlin.core.appearance3.appearance3PetPose
import dev.hermeskotlin.core.pet.PetSprite
import dev.hermeskotlin.core.pet.PetState
import dev.hermeskotlin.core.settings.SettingsStore
import dev.hermeskotlin.ui.appearance3.Appearance3PetShare
import dev.hermeskotlin.ui.overlay.OverlayDrag
import dev.hermeskotlin.ui.overlay.OverlayPermission
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch
import org.koin.core.context.GlobalContext

/**
 * The pet floating over other apps (Settings › Appearance › Pet over other apps; nawnie/hermes-companion-android's
 * PetOverlayService, MIT, adapted): the chat's pet in a small window that acts out what the agent does, read from the
 * app's own connection ([Appearance3AgentPulse]). A tap opens the app; it can be dragged; the notification's Stop turns
 * the setting off. It hides while Kyllene's own screens are in sight (the pet is on the composer there) and while the
 * phone is locked, stops animating while the screen is off, never takes focus or the keyboard, and Android hides it
 * over windows that ask for no overlays (password and payment screens that set it, Settings).
 */
class Appearance3PetOverlayService : Service() {
    private lateinit var windows: WindowManager
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var view: SpriteView? = null
    private var params: WindowManager.LayoutParams? = null
    private var shownSprite: PetSprite? = null
    private var appInSight = false
    private var locked = false

    private val screen = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            when (intent.action) {
                Intent.ACTION_SCREEN_OFF -> { locked = true; refresh() }
                Intent.ACTION_SCREEN_ON -> { locked = keyguardLocked(); refresh() }
                Intent.ACTION_USER_PRESENT -> { locked = false; refresh() }
            }
        }
    }

    override fun onCreate() {
        super.onCreate()
        windows = getSystemService(WindowManager::class.java)
        val manager = getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(NotificationChannel(CHANNEL, getString(R.string.a3_overlay_channel), NotificationManager.IMPORTANCE_LOW))
        if (Build.VERSION.SDK_INT >= 34) {
            startForeground(NOTIFICATION_ID, notification(), ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
        } else {
            startForeground(NOTIFICATION_ID, notification())
        }
        locked = keyguardLocked()
        ContextCompat.registerReceiver(
            this, screen,
            IntentFilter().apply { addAction(Intent.ACTION_SCREEN_OFF); addAction(Intent.ACTION_SCREEN_ON); addAction(Intent.ACTION_USER_PRESENT) },
            ContextCompat.RECEIVER_NOT_EXPORTED,
        )
        val koin = GlobalContext.getOrNull()
        val visibility = koin?.getOrNull<AppVisibility>()
        val pulse = koin?.getOrNull<Appearance3AgentPulse>()
        scope.launch {
            visibility?.visible?.collect { appInSight = it; refresh() }
        }
        scope.launch {
            Appearance3PetShare.sprite.collect { sprite ->
                if (sprite == null) stopSelf() else if (sprite !== shownSprite) { shownSprite = sprite; rebuild(sprite) }
            }
        }
        if (pulse != null) scope.launch {
            // Collected only while the service runs: no poll, the app's own events.
            pulse.pulse.collect { view?.pulse = it }
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            GlobalContext.getOrNull()?.getOrNull<SettingsStore>()?.update {
                it.copy(appearance3Device = it.appearance3Device.copy(petOverlay = false))
            }
            stopSelf()
            return START_NOT_STICKY
        }
        if (!OverlayPermission.granted(this)) {
            stopSelf()
            return START_NOT_STICKY
        }
        return START_NOT_STICKY
    }

    private fun keyguardLocked(): Boolean = getSystemService(KeyguardManager::class.java)?.isKeyguardLocked == true

    /** Shown only with the phone unlocked and none of Kyllene's screens in sight. */
    private fun refresh() {
        val v = view ?: return
        val show = !locked && !appInSight
        v.visibility = if (show) View.VISIBLE else View.GONE
        if (show) v.resumeAnimation() else v.pauseAnimation()
    }

    private fun rebuild(sprite: PetSprite) {
        remove()
        val sheet = BitmapFactory.decodeByteArray(sprite.sheet, 0, sprite.sheet.size) ?: run { stopSelf(); return }
        val density = resources.displayMetrics.density
        val height = (72 * density).toInt()
        val width = (height.toFloat() * sprite.frameW / sprite.frameH.coerceAtLeast(1)).toInt().coerceAtLeast(1)
        val p = WindowManager.LayoutParams(
            width, height,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.BOTTOM or Gravity.END
            x = lastX ?: (12 * density).toInt()
            y = lastY ?: (140 * density).toInt()
        }
        val v = SpriteView(sprite, sheet).apply { contentDescription = getString(R.string.a3_overlay_pet) }
        try {
            windows.addView(v, p)
        } catch (_: RuntimeException) {
            stopSelf()
            return
        }
        OverlayDrag.attach(v, p, windows, fromRight = true, fromBottom = true, onTap = ::openApp, onMoved = { x, y -> lastX = x; lastY = y })
        view = v
        params = p
        refresh()
    }

    private fun openApp() {
        val launch = Intent(this, HeraldActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        runCatching { startActivity(launch) }
    }

    private fun remove() {
        view?.let { it.pauseAnimation(); runCatching { windows.removeView(it) } }
        view = null
        params = null
    }

    private fun notification(): Notification {
        val open = PendingIntent.getActivity(
            this, 0, Intent(this, HeraldActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val stop = PendingIntent.getService(
            this, 1, Intent(this, Appearance3PetOverlayService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        return Notification.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(getString(R.string.a3_overlay_notice))
            .setContentText(getString(R.string.a3_overlay_notice_text))
            .setContentIntent(open)
            .setOngoing(true)
            .setVisibility(Notification.VISIBILITY_SECRET)
            .addAction(Notification.Action.Builder(null, getString(R.string.a3_overlay_stop), stop).build())
            .build()
    }

    override fun onDestroy() {
        runCatching { unregisterReceiver(screen) }
        scope.cancel()
        remove()
        running = false
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    /** The sprite, stepping through the row for the agent's pose; it ticks only while shown with the screen on. */
    private inner class SpriteView(private val sprite: PetSprite, private val sheet: Bitmap) : View(this) {
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        private val ticker = Handler(Looper.getMainLooper())
        private var frame = 0
        private var pose = PetState.Idle
        var pulse: Appearance3Pulse = Appearance3Pulse()
            set(value) {
                field = value
                pose = appearance3PetPose(value, System.currentTimeMillis())
                frame = 0
                invalidate()
            }

        private val tick = object : Runnable {
            override fun run() {
                pose = appearance3PetPose(pulse, System.currentTimeMillis())
                val frames = sprite.rowFor(pose).second.coerceAtLeast(1)
                frame = (frame + 1) % frames
                invalidate()
                ticker.postDelayed(this, frameMs(frames))
            }
        }

        /** No faster than 8 frames a second, whatever the sheet asks. */
        private fun frameMs(frames: Int): Long = (sprite.loopMs / frames).toLong().coerceAtLeast(MIN_FRAME_MS)

        fun pauseAnimation() = ticker.removeCallbacks(tick)

        fun resumeAnimation() {
            ticker.removeCallbacks(tick)
            val interactive = getSystemService(PowerManager::class.java)?.isInteractive != false
            if (isAttachedToWindow && visibility == VISIBLE && interactive) ticker.post(tick)
        }

        override fun onAttachedToWindow() {
            super.onAttachedToWindow()
            resumeAnimation()
        }

        override fun onDetachedFromWindow() {
            pauseAnimation()
            super.onDetachedFromWindow()
        }

        override fun onDraw(canvas: Canvas) {
            super.onDraw(canvas)
            val (row, frames) = sprite.rowFor(pose)
            val f = frame % frames.coerceAtLeast(1)
            val safeRow = if ((row + 1) * sprite.frameH <= sheet.height) row else 0
            val source = Rect(f * sprite.frameW, safeRow * sprite.frameH, (f + 1) * sprite.frameW, (safeRow + 1) * sprite.frameH)
            canvas.drawBitmap(sheet, source, Rect(0, 0, width, height), paint)
        }
    }

    companion object {
        @Volatile
        var running: Boolean = false
            private set

        /** Where it was dragged to, kept while the app runs. */
        private var lastX: Int? = null
        private var lastY: Int? = null

        const val ACTION_STOP = "dev.hermeskotlin.android.appearance3.PET_STOP"
        private const val CHANNEL = "a3_pet_overlay"
        private const val NOTIFICATION_ID = 7_431
        private const val MIN_FRAME_MS = 125L

        /** Starts it (from a moment the app is in sight: Android allows a foreground service to start then). */
        fun start(context: Context) {
            if (running) return
            running = true
            runCatching { ContextCompat.startForegroundService(context, Intent(context, Appearance3PetOverlayService::class.java)) }
                .onFailure { running = false }
        }

        fun stop(context: Context) {
            if (!running) return
            context.stopService(Intent(context, Appearance3PetOverlayService::class.java))
            running = false
        }
    }
}

/**
 * Starts the floating pet when it's wanted — the setting on, the overlay permission granted, a pet to show — at a moment
 * the app is in sight, and stops it when it isn't wanted any more. Started once from HermesApplication.
 */
class Appearance3PetOverlay(private val context: Context, private val settings: SettingsStore, private val visibility: AppVisibility) {
    fun start() {
        CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate).launch {
            combine(settings.settings, Appearance3PetShare.sprite, visibility.visible) { prefs, sprite, inSight ->
                Triple(prefs?.appearance3Device?.petOverlay == true, sprite != null, inSight)
            }.collect { (on, hasPet, inSight) ->
                when {
                    !on || !hasPet -> Appearance3PetOverlayService.stop(context)
                    inSight && OverlayPermission.granted(context) -> Appearance3PetOverlayService.start(context)
                }
            }
        }
    }
}

package dev.hermeskotlin.android.appearance3

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
import android.service.wallpaper.WallpaperService
import android.view.SurfaceHolder
import dev.hermeskotlin.core.appearance3.Appearance3AgentPulse
import dev.hermeskotlin.core.appearance3.Appearance3Pulse
import dev.hermeskotlin.core.appearance3.Appearance3PulseKind
import dev.hermeskotlin.core.appearance3.Appearance3Ripples
import dev.hermeskotlin.core.appearance3.appearance3Stars
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import org.koin.core.context.GlobalContext
import kotlin.math.sin

/**
 * The live wallpaper (A-C-I-SOFTWARE-AND-DEVELOPMENT/M.U.S.E's ObservatoryWallpaperService, MIT, reimplemented over our
 * own events): a still starfield with a ripple for every action the agent takes and a slow glow while a turn runs, read
 * from the app's open connection ([Appearance3AgentPulse]) — it asks the gateway nothing and polls nothing. With no
 * connection it is a dim, still sky. It draws only while visible: hidden, it stops listening and drawing; idle, it
 * draws one frame and sleeps; it animates at most [FRAME_MS] apart while a ripple spreads or a turn runs.
 */
class Appearance3WallpaperService : WallpaperService() {
    override fun onCreateEngine(): Engine = PulseEngine()

    private inner class PulseEngine : Engine() {
        private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
        private var listening: Job? = null
        private var animating: Job? = null
        private var pulse = Appearance3Pulse()
        private var lastCount = -1L
        private val ripples = Appearance3Ripples()
        private val stars = appearance3Stars(STARS)
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        private var sky: Paint? = null
        private var width = 0
        private var height = 0

        override fun onSurfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) {
            super.onSurfaceChanged(holder, format, width, height)
            this.width = width
            this.height = height
            sky = Paint().apply {
                shader = LinearGradient(0f, 0f, 0f, height.toFloat(), Color.rgb(6, 8, 18), Color.rgb(18, 14, 34), Shader.TileMode.CLAMP)
            }
            if (isVisible) draw()
        }

        override fun onVisibilityChanged(visible: Boolean) {
            super.onVisibilityChanged(visible)
            if (visible) listen() else rest()
        }

        override fun onSurfaceDestroyed(holder: SurfaceHolder) {
            rest()
            super.onSurfaceDestroyed(holder)
        }

        override fun onDestroy() {
            scope.cancel()
            super.onDestroy()
        }

        private fun listen() {
            draw()
            if (listening != null) return
            val source = GlobalContext.getOrNull()?.getOrNull<Appearance3AgentPulse>() ?: return
            listening = scope.launch {
                source.pulse.collect { next ->
                    val now = System.currentTimeMillis()
                    // A count we've seen before is the same pulse coming back after the wallpaper was hidden.
                    if (lastCount >= 0 && next.count > lastCount && next.last != null) ripples.add(next.last!!, now)
                    lastCount = next.count
                    pulse = next
                    wake()
                }
            }
        }

        private fun rest() {
            listening?.cancel()
            listening = null
            animating?.cancel()
            animating = null
        }

        /** Animates while there's something moving, then draws the still frame and stops. */
        private fun wake() {
            if (animating?.isActive == true) return
            animating = scope.launch {
                while (isActive && isVisible) {
                    val moving = ripples.prune(System.currentTimeMillis()) || (pulse.connected && pulse.busy)
                    draw()
                    if (!moving) break
                    delay(FRAME_MS)
                }
            }
        }

        private fun draw() {
            if (width == 0 || height == 0) return
            val holder = surfaceHolder
            val canvas = runCatching { holder.lockCanvas() }.getOrNull() ?: return
            try {
                paint(canvas, System.currentTimeMillis())
            } finally {
                runCatching { holder.unlockCanvasAndPost(canvas) }
            }
        }

        private fun paint(canvas: Canvas, now: Long) {
            val w = width.toFloat()
            val h = height.toFloat()
            canvas.drawRect(0f, 0f, w, h, sky ?: Paint().apply { color = Color.BLACK })
            val connected = pulse.connected
            val dim = if (connected) 1f else 0.4f
            paint.style = Paint.Style.FILL
            for (s in stars) {
                paint.color = Color.argb((255 * s[3] * dim).toInt(), 220, 226, 255)
                canvas.drawCircle(s[0] * w, s[1] * h, s[2] * resources.displayMetrics.density, paint)
            }
            if (connected && pulse.busy) {
                // A slow glow at the centre while a turn runs.
                val breath = 0.5f + 0.5f * sin(now / 900.0).toFloat()
                paint.color = Color.argb((40 + 50 * breath).toInt(), 120, 140, 255)
                canvas.drawCircle(w / 2, h * 0.45f, w * (0.18f + 0.04f * breath), paint)
            }
            paint.style = Paint.Style.STROKE
            paint.strokeWidth = 2.5f * resources.displayMetrics.density
            for (r in ripples.ripples) {
                val p = ripples.progress(r, now)
                val (red, green, blue) = colorOf(r.kind)
                paint.color = Color.argb((200 * (1f - p)).toInt(), red, green, blue)
                canvas.drawCircle(r.x * w, r.y * h, w * (0.04f + 0.36f * p), paint)
            }
        }

        private fun colorOf(kind: Appearance3PulseKind): Triple<Int, Int, Int> = when (kind) {
            Appearance3PulseKind.Started -> Triple(130, 160, 255)
            Appearance3PulseKind.Tool -> Triple(120, 230, 200)
            Appearance3PulseKind.Asking -> Triple(255, 210, 90)
            Appearance3PulseKind.Finished -> Triple(200, 170, 255)
            Appearance3PulseKind.Failed -> Triple(255, 110, 110)
        }
    }

    private companion object {
        const val STARS = 140
        /** About 10 frames a second while something moves; none while still. */
        const val FRAME_MS = 100L
    }
}

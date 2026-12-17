package dev.hermeskotlin.android.notify

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.provider.Settings
import android.util.TypedValue
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import dev.hermeskotlin.android.R
import dev.hermeskotlin.core.settings.SettingsStore
import dev.hermeskotlin.core.voice.VoiceCallNotice
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import kotlin.math.abs

/**
 * The floating voice-chat bubble (Settings › Voice › Floating voice bubble): while a voice chat runs and none of
 * Herald's screens is in sight, a small pill over other apps says how the chat is going (the call notification's own
 * line: Listening…, Thinking…, the tool at work), opens it on a tap and ends it with its Stop. It can be dragged out
 * of the way. It needs "Display over other apps"; without it, there's only the notification, as before.
 */
internal class VoiceChatBubble(
    private val context: Context,
    private val notice: StateFlow<VoiceCallNotice?>,
    private val visible: StateFlow<Boolean>,
    private val settings: SettingsStore,
    private val onOpen: () -> Unit,
    private val onStop: () -> Unit,
) {
    private val windows = context.getSystemService(WindowManager::class.java)
    private var view: LinearLayout? = null
    private var label: TextView? = null
    private var job: Job? = null
    /** Where it was dragged to, kept while the chat lasts. */
    private var x = 0
    private var y = 0

    /** Follows the chat until [close]. */
    fun start() {
        job?.cancel()
        job = CoroutineScope(Dispatchers.Main.immediate).launch {
            combine(notice, visible, settings.settings) { now, inSight, prefs ->
                val wanted = prefs?.voiceChatBubble == true && !inSight && runCatching { Settings.canDrawOverlays(context) }.getOrDefault(false)
                if (wanted) now?.line.orEmpty() else null
            }.distinctUntilChanged().collect { line -> if (line == null) hide() else show(line) }
        }
    }

    fun close() {
        job?.cancel()
        job = null
        hide()
    }

    private fun show(line: String) {
        val shown = view
        if (shown != null) {
            label?.text = line
            return
        }
        val pill = build(line)
        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.TOP or Gravity.END
            this.x = this@VoiceChatBubble.x.takeIf { it != 0 } ?: dp(12)
            this.y = this@VoiceChatBubble.y.takeIf { it != 0 } ?: dp(160)
        }
        if (runCatching { windows.addView(pill, params) }.isFailure) return
        draggable(pill, params)
        view = pill
    }

    private fun hide() {
        view?.let { runCatching { windows.removeView(it) } }
        view = null
        label = null
    }

    private fun build(line: String): LinearLayout {
        val pill = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(10), dp(6), dp(6), dp(6))
            background = GradientDrawable().apply {
                cornerRadius = dp(24).toFloat()
                setColor(0xEE1F2430.toInt())
            }
            elevation = dp(6).toFloat()
            contentDescription = context.getString(R.string.port2_vo_bubble_open)
        }
        val mic = ImageView(context).apply {
            setImageResource(R.drawable.port2_bubble_mic)
            layoutParams = LinearLayout.LayoutParams(dp(22), dp(22))
        }
        val text = TextView(context).apply {
            this.text = line
            setTextColor(0xFFFFFFFF.toInt())
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
            maxLines = 1
            maxWidth = dp(170)
            ellipsize = android.text.TextUtils.TruncateAt.END
            setPadding(dp(8), 0, dp(8), 0)
        }
        val stop = ImageView(context).apply {
            setImageResource(R.drawable.port2_bubble_stop)
            layoutParams = LinearLayout.LayoutParams(dp(32), dp(32))
            setPadding(dp(6), dp(6), dp(6), dp(6))
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(0xFFE5484D.toInt())
            }
            contentDescription = context.getString(R.string.port2_vo_bubble_stop)
            setOnClickListener { onStop() }
        }
        pill.addView(mic)
        pill.addView(text)
        pill.addView(stop)
        label = text
        return pill
    }

    /** Dragged by its body; a tap that doesn't move opens the chat. */
    @SuppressLint("ClickableViewAccessibility")
    private fun draggable(pill: View, params: WindowManager.LayoutParams) {
        var downX = 0f
        var downY = 0f
        var startX = 0
        var startY = 0
        var moved = false
        pill.setOnClickListener { onOpen() }
        pill.setOnTouchListener { _, event ->
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    downX = event.rawX
                    downY = event.rawY
                    startX = params.x
                    startY = params.y
                    moved = false
                    false
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = event.rawX - downX
                    val dy = event.rawY - downY
                    if (!moved && abs(dx) + abs(dy) < dp(8)) return@setOnTouchListener false
                    moved = true
                    // Gravity END: x counts from the right edge.
                    params.x = (startX - dx).toInt().coerceAtLeast(0)
                    params.y = (startY + dy).toInt().coerceAtLeast(0)
                    x = params.x
                    y = params.y
                    runCatching { windows.updateViewLayout(pill, params) }
                    true
                }
                MotionEvent.ACTION_UP -> moved
                else -> false
            }
        }
    }

    private fun dp(value: Int): Int = (value * context.resources.displayMetrics.density).toInt()
}

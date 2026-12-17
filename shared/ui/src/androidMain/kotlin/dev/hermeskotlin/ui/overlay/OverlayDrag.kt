package dev.hermeskotlin.ui.overlay

import android.annotation.SuppressLint
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import kotlin.math.abs

/**
 * Dragging a window floated over other apps (the voice-chat bubble, the pet): moved by its body, a tap that doesn't move
 * calls [onTap]. [fromRight] is true for a window placed from the right edge (gravity END), whose x counts leftwards.
 * [onMoved] gets each new position, so the owner can keep it.
 */
object OverlayDrag {
    @SuppressLint("ClickableViewAccessibility")
    fun attach(
        view: View,
        params: WindowManager.LayoutParams,
        windows: WindowManager,
        fromRight: Boolean,
        onTap: () -> Unit,
        onMoved: (x: Int, y: Int) -> Unit = { _, _ -> },
        fromBottom: Boolean = false,
    ) {
        val slop = 8 * view.resources.displayMetrics.density
        var downX = 0f
        var downY = 0f
        var startX = 0
        var startY = 0
        var moved = false
        view.setOnClickListener { onTap() }
        view.setOnTouchListener { _, event ->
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
                    if (!moved && abs(dx) + abs(dy) < slop) return@setOnTouchListener false
                    moved = true
                    params.x = (if (fromRight) startX - dx else startX + dx).toInt().coerceAtLeast(0)
                    params.y = (if (fromBottom) startY - dy else startY + dy).toInt().coerceAtLeast(0)
                    onMoved(params.x, params.y)
                    runCatching { windows.updateViewLayout(view, params) }
                    true
                }
                MotionEvent.ACTION_UP -> moved
                else -> false
            }
        }
    }
}

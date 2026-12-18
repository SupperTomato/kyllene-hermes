package dev.hermeskotlin.android.eink4

import android.app.Activity
import android.os.SystemClock
import android.view.InputDevice
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.ViewConfiguration
import dev.hermeskotlin.core.settings.SettingsStore
import org.koin.core.context.GlobalContext

/**
 * Volume keys as page turns for the E Ink look (zenibako's Kompakt branch, reimplemented): with the look and its
 * paging switch on, volume down scrolls the list in the middle of the screen down by most of a screen and volume up
 * back, as one mouse-wheel step that Compose's lists take without needing focus. True when the key was used (the
 * volume then stays as it is); false leaves the key to the rest of the app and the system.
 */
object EInk4Paging {
    /** How much of the screen one page turn moves, leaving a few lines to read on from. */
    private const val PAGE_SHARE = 0.85f

    fun onKey(activity: Activity, event: KeyEvent): Boolean {
        if (event.keyCode != KeyEvent.KEYCODE_VOLUME_DOWN && event.keyCode != KeyEvent.KEYCODE_VOLUME_UP) return false
        val e = GlobalContext.getOrNull()?.getOrNull<SettingsStore>()?.settings?.value?.eInk4 ?: return false
        if (!e.enabled || !e.volumePaging) return false
        // Down and its repeats turn pages; the key's release is swallowed too, so the volume never changes.
        if (event.action == KeyEvent.ACTION_DOWN) turn(activity, forward = event.keyCode == KeyEvent.KEYCODE_VOLUME_DOWN)
        return true
    }

    private fun turn(activity: Activity, forward: Boolean) {
        val view = activity.window?.decorView ?: return
        val height = view.height.takeIf { it > 0 } ?: return
        val factor = ViewConfiguration.get(activity).scaledVerticalScrollFactor.takeIf { it > 0f } ?: return
        val steps = eInk4WheelSteps(height, factor, PAGE_SHARE)
        val now = SystemClock.uptimeMillis()
        val props = MotionEvent.PointerProperties().apply { id = 0; toolType = MotionEvent.TOOL_TYPE_MOUSE }
        val coords = MotionEvent.PointerCoords().apply {
            x = view.width / 2f
            y = height / 2f
            // A wheel turned towards the user scrolls down: a negative vertical scroll.
            setAxisValue(MotionEvent.AXIS_VSCROLL, if (forward) -steps else steps)
        }
        val scroll = MotionEvent.obtain(now, now, MotionEvent.ACTION_SCROLL, 1, arrayOf(props), arrayOf(coords), 0, 0, 1f, 1f, 0, 0, InputDevice.SOURCE_MOUSE, 0)
        try {
            view.dispatchGenericMotionEvent(scroll)
        } finally {
            scroll.recycle()
        }
    }
}

/** The wheel steps that scroll [share] of a [heightPx] screen when each step moves [pxPerStep]. */
internal fun eInk4WheelSteps(heightPx: Int, pxPerStep: Float, share: Float): Float = heightPx * share / pxPerStep

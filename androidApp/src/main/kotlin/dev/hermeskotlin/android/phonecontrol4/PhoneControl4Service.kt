package dev.hermeskotlin.android.phonecontrol4

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Path
import android.graphics.Rect
import android.os.Build
import android.os.Bundle
import android.view.Display
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import android.view.accessibility.AccessibilityWindowInfo
import dev.hermeskotlin.core.entry3.Entry3ScreenPrivacy
import dev.hermeskotlin.core.phone.PhoneToolException
import dev.hermeskotlin.core.phonecontrol4.ControlBounds
import dev.hermeskotlin.core.phonecontrol4.ControlDirection
import dev.hermeskotlin.core.phonecontrol4.ControlKey
import dev.hermeskotlin.core.phonecontrol4.ControlNode
import dev.hermeskotlin.core.phonecontrol4.ControlScreenState
import kotlinx.coroutines.delay
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.coroutines.resume

/**
 * Luna's screen-control service (phonecontrol4, after silversurfer915's accessibility service, MIT): what lets the
 * agent read the screen, tap, type, swipe, scroll and press keys, in a session the user allowed. Its own service, apart
 * from the assistant's screen reader (entry3) and the talk key (sensitivecontrol), so the user turns each on separately.
 * Its component is disabled until Settings › Phone › Screen control › Luna's control service is on, so Android doesn't
 * list it under Accessibility before then. It acts on no events and records nothing: it only answers a session's steps.
 */
class PhoneControl4Service : AccessibilityService() {
    override fun onServiceConnected() {
        super.onServiceConnected()
        active = this
    }

    // Deliberately empty: it acts only when a step asks.
    override fun onAccessibilityEvent(event: AccessibilityEvent?) = Unit

    override fun onInterrupt() = Unit

    override fun onUnbind(intent: Intent?): Boolean {
        if (active === this) active = null
        return super.onUnbind(intent)
    }

    override fun onDestroy() {
        if (active === this) active = null
        super.onDestroy()
    }

    // ---- Reading ----

    /** The window in front, flattened: password fields and everything under them left out, at most [MAX_NODES]. */
    suspend fun screen(): ControlScreenState {
        val root = rootInActiveWindow ?: throw PhoneToolException("Nothing is on screen to read (the screen may be off).")
        val out = ArrayList<ControlNode>()
        var password = false
        fun walk(node: AccessibilityNodeInfo, depth: Int) {
            if (depth > MAX_DEPTH || out.size >= MAX_NODES || !node.isVisibleToUser) return
            if (node.isPassword || (Build.VERSION.SDK_INT >= 26 && Entry3ScreenPrivacy.isPasswordInput(node.inputType))) {
                if (node.isFocused) password = true
                return
            }
            val r = Rect().also(node::getBoundsInScreen)
            out += ControlNode(
                text = node.text?.toString(),
                description = node.contentDescription?.toString(),
                kind = node.className?.toString().orEmpty(),
                viewId = node.viewIdResourceName,
                app = node.packageName?.toString(),
                bounds = ControlBounds(r.left, r.top, r.right, r.bottom),
                clickable = node.isClickable || node.isLongClickable,
                editable = node.isEditable,
                scrollable = node.isScrollable,
                focused = node.isFocused,
                hint = if (Build.VERSION.SDK_INT >= 26) node.hintText?.toString() else null,
            )
            for (i in 0 until node.childCount) node.getChild(i)?.let { walk(it, depth + 1) }
        }
        walk(root, 0)
        return ControlScreenState(root.packageName?.toString(), out, secure(root.windowId), passwordFocused = password)
    }

    /** The app whose window is on top under [x],[y]: the shade or a dialog over the app, when there is one. */
    fun appAt(x: Float, y: Float): String? {
        val r = Rect()
        return windows.orEmpty()
            .filter { w -> w.getBoundsInScreen(r); r.contains(x.toInt(), y.toInt()) }
            .maxByOrNull(AccessibilityWindowInfo::getLayer)
            ?.root?.packageName?.toString()
    }

    private var secureCache: Triple<Int, Long, Boolean?>? = null

    /**
     * Whether window [id] is marked secure: Android 14 and later refuse a screenshot of such a window with its own error,
     * which is the only way an accessibility service can tell. Nothing of the capture is kept. Null before Android 14, or
     * when the phone didn't say.
     */
    private suspend fun secure(id: Int): Boolean? {
        if (Build.VERSION.SDK_INT < 34) return null
        secureCache?.let { (window, at, secure) -> if (window == id && System.currentTimeMillis() - at < SECURE_CACHE_MS) return secure }
        var answer: Boolean? = null
        for (attempt in 0..1) {
            val result = withTimeoutOrNull(2_000) {
                suspendCancellableCoroutine<Int> { cont ->
                    takeScreenshotOfWindow(
                        id, mainExecutor,
                        object : TakeScreenshotCallback {
                            override fun onSuccess(screenshot: ScreenshotResult) {
                                runCatching { screenshot.hardwareBuffer.close() }
                                if (cont.isActive) cont.resume(0)
                            }

                            override fun onFailure(errorCode: Int) {
                                if (cont.isActive) cont.resume(errorCode)
                            }
                        },
                    )
                }
            }
            if (result == ERROR_TAKE_SCREENSHOT_INTERVAL_TIME_SHORT && attempt == 0) {
                delay(400)
                continue
            }
            answer = when (result) {
                0 -> false
                ERROR_TAKE_SCREENSHOT_SECURE_WINDOW -> true
                else -> null
            }
            break
        }
        secureCache = Triple(id, System.currentTimeMillis(), answer)
        return answer
    }

    // ---- Acting ----

    suspend fun gesture(path: Path, ms: Long): Boolean {
        val gesture = GestureDescription.Builder().addStroke(GestureDescription.StrokeDescription(path, 0, ms.coerceAtLeast(1))).build()
        return withTimeoutOrNull(ms + 3_000) {
            suspendCancellableCoroutine<Boolean> { cont ->
                val sent = dispatchGesture(
                    gesture,
                    object : GestureResultCallback() {
                        override fun onCompleted(description: GestureDescription?) { if (cont.isActive) cont.resume(true) }
                        override fun onCancelled(description: GestureDescription?) { if (cont.isActive) cont.resume(false) }
                    },
                    null,
                )
                if (!sent && cont.isActive) cont.resume(false)
            }
        } ?: false
    }

    suspend fun tap(x: Float, y: Float, long: Boolean): Boolean = gesture(Path().apply { moveTo(x, y) }, if (long) LONG_PRESS_MS else TAP_MS)

    suspend fun swipe(x: Float, y: Float, x2: Float, y2: Float, ms: Int): Boolean =
        gesture(Path().apply { moveTo(x, y); lineTo(x2, y2) }, ms.toLong())

    /** The list under [x],[y] (else the largest one) moved a page [direction], by its own action or by a swipe. */
    suspend fun scroll(direction: ControlDirection, x: Float?, y: Float?): Boolean {
        val root = rootInActiveWindow ?: return false
        val lists = ArrayList<AccessibilityNodeInfo>()
        fun find(node: AccessibilityNodeInfo, depth: Int) {
            if (depth > MAX_DEPTH || lists.size > 50) return
            if (node.isScrollable && node.isVisibleToUser) lists += node
            for (i in 0 until node.childCount) node.getChild(i)?.let { find(it, depth + 1) }
        }
        find(root, 0)
        val r = Rect()
        fun area(n: AccessibilityNodeInfo): Long { n.getBoundsInScreen(r); return r.width().toLong() * r.height() }
        val target = if (x != null && y != null) {
            lists.filter { n -> n.getBoundsInScreen(r); r.contains(x.toInt(), y.toInt()) }.minByOrNull(::area)
        } else {
            lists.maxByOrNull(::area)
        } ?: return false
        val action = when (direction) {
            ControlDirection.Down -> AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_DOWN
            ControlDirection.Up -> AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_UP
            ControlDirection.Left -> AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_LEFT
            ControlDirection.Right -> AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_RIGHT
        }
        if (target.actionList.any { it.id == action.id } && target.performAction(action.id)) return true
        val fallback = if (direction == ControlDirection.Down || direction == ControlDirection.Right) {
            AccessibilityNodeInfo.ACTION_SCROLL_FORWARD
        } else {
            AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD
        }
        if (target.performAction(fallback)) return true
        // Some lists take no action at all: a finger's swipe across them, as a hand would.
        target.getBoundsInScreen(r)
        val cx = r.exactCenterX()
        val cy = r.exactCenterY()
        val dx = r.width() * 0.35f
        val dy = r.height() * 0.35f
        return when (direction) {
            ControlDirection.Down -> swipe(cx, cy + dy, cx, cy - dy, 350)
            ControlDirection.Up -> swipe(cx, cy - dy, cx, cy + dy, 350)
            ControlDirection.Right -> swipe(cx + dx, cy, cx - dx, cy, 350)
            ControlDirection.Left -> swipe(cx - dx, cy, cx + dx, cy, 350)
        }
    }

    /** [text] set in the field with the cursor (it replaces what's there). Never a password field. */
    fun type(text: String): Boolean {
        val field = rootInActiveWindow?.findFocus(AccessibilityNodeInfo.FOCUS_INPUT)
            ?: throw PhoneToolException("No field has the cursor. Tap one first, then type.")
        if (field.isPassword || (Build.VERSION.SDK_INT >= 26 && Entry3ScreenPrivacy.isPasswordInput(field.inputType))) {
            throw PhoneToolException("The field with the cursor is a password field: Luna never types into password fields.")
        }
        val args = Bundle().apply { putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, text) }
        return field.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)
    }

    fun key(key: ControlKey): Boolean = when (key) {
        ControlKey.Back -> performGlobalAction(GLOBAL_ACTION_BACK)
        ControlKey.Home -> performGlobalAction(GLOBAL_ACTION_HOME)
        ControlKey.Recents -> performGlobalAction(GLOBAL_ACTION_RECENTS)
        ControlKey.Notifications -> performGlobalAction(GLOBAL_ACTION_NOTIFICATIONS)
        ControlKey.Enter -> {
            val field = rootInActiveWindow?.findFocus(AccessibilityNodeInfo.FOCUS_INPUT)
            Build.VERSION.SDK_INT >= 30 && field != null && field.performAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_IME_ENTER.id)
        }
    }

    /** The whole screen as a bitmap (Android 11 and later); secure windows come out black. */
    suspend fun capture(): Bitmap {
        if (Build.VERSION.SDK_INT < 30) throw PhoneToolException("Screenshots need Android 11 or later.")
        return withTimeoutOrNull(5_000) {
            suspendCancellableCoroutine<Bitmap?> { cont ->
                takeScreenshot(
                    Display.DEFAULT_DISPLAY, mainExecutor,
                    object : TakeScreenshotCallback {
                        override fun onSuccess(screenshot: ScreenshotResult) {
                            val buffer = screenshot.hardwareBuffer
                            val bitmap = runCatching {
                                Bitmap.wrapHardwareBuffer(buffer, screenshot.colorSpace)?.copy(Bitmap.Config.ARGB_8888, false)
                            }.getOrNull()
                            runCatching { buffer.close() }
                            if (cont.isActive) cont.resume(bitmap)
                        }

                        override fun onFailure(errorCode: Int) {
                            if (cont.isActive) cont.resume(null)
                        }
                    },
                )
            }
        } ?: throw PhoneToolException("The phone didn't take the screenshot; try again in a moment.")
    }

    companion object {
        @Volatile
        internal var active: PhoneControl4Service? = null

        private const val MAX_DEPTH = 40
        private const val MAX_NODES = 1_500
        private const val TAP_MS = 50L
        private const val LONG_PRESS_MS = 650L
        private const val SECURE_CACHE_MS = 3_000L
    }
}

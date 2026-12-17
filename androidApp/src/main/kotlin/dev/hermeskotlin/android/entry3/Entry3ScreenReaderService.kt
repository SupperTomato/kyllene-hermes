package dev.hermeskotlin.android.entry3

import android.accessibilityservice.AccessibilityService
import android.content.Context
import android.content.Intent
import android.graphics.Rect
import android.os.Build
import android.os.Bundle
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import dev.hermeskotlin.core.entry3.Entry3PanelOpening
import dev.hermeskotlin.core.entry3.Entry3ScreenPrivacy
import dev.hermeskotlin.core.entry3.entry3AssistGesture
import dev.hermeskotlin.core.entry3.entry3PanelOpening
import dev.hermeskotlin.core.settings.EntryAutomation3Settings
import dev.hermeskotlin.core.settings.SettingsStore
import dev.hermeskotlin.ui.assistant.ScreenItem
import dev.hermeskotlin.ui.assistant.ScreenRegion
import org.koin.core.context.GlobalContext

/**
 * Kyllene's screen reader for the assistant (R3-14-10, after hermes-mobile-build's ScreenReaderService, Apache-2.0): read
 * only when the assistant is called up and Android handed it no screen. It acts on no events, skips password fields and
 * everything under them, masks codes, and keeps nothing. Its component is disabled unless Settings › Triggers and
 * shortcuts › Read the screen when Android gives none is on, so it isn't even listed in Accessibility before that.
 */
class Entry3ScreenReaderService : AccessibilityService() {
    override fun onServiceConnected() {
        super.onServiceConnected()
        active = this
    }

    // Deliberately empty: the service reads only when the assistant asks, once.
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

    /** The window in front's text, each line where it sits on screen (so circling still works). */
    fun snapshot(): List<ScreenItem> {
        val root = rootInActiveWindow ?: return emptyList()
        // Our own windows (the assistant's panel) are not the screen asked about.
        if (root.packageName?.toString() == packageName) return emptyList()
        val out = ArrayList<ScreenItem>()
        collect(root, out, 0)
        return Entry3ScreenPrivacy.cleanBy(out, { it.text }, { item, text -> item.copy(text = text) })
    }

    private fun collect(node: AccessibilityNodeInfo, out: MutableList<ScreenItem>, depth: Int) {
        if (depth > MAX_DEPTH || !node.isVisibleToUser) return
        // The whole subtree: a password field's container may carry its label.
        if (node.isPassword) return
        if (Build.VERSION.SDK_INT >= 26 && Entry3ScreenPrivacy.isPasswordInput(node.inputType)) return
        val text = node.text?.toString()?.takeIf { it.isNotBlank() } ?: node.contentDescription?.toString()?.takeIf { it.isNotBlank() }
        if (text != null) {
            val r = Rect().also(node::getBoundsInScreen)
            out += ScreenItem(text, ScreenRegion(r.left.toFloat(), r.top.toFloat(), r.right.toFloat(), r.bottom.toFloat()))
        }
        for (i in 0 until node.childCount) node.getChild(i)?.let { collect(it, out, depth + 1) }
    }

    companion object {
        @Volatile
        internal var active: Entry3ScreenReaderService? = null
        private const val MAX_DEPTH = 40

        fun connected(context: Context): Boolean = active != null
    }
}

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
 * The assistant's round-3 entry (R3-14-4, R3-14-3, R3-14-10), called from HeraldAssistSession with a few lines: which
 * gesture called it up, whether the screen's text goes through the privacy rules, and the accessibility service's
 * snapshot when Android hands the assistant no screen.
 */
object Entry3Assist {
    private fun own(): EntryAutomation3Settings =
        GlobalContext.getOrNull()?.getOrNull<SettingsStore>()?.settings?.value?.entryAutomation3 ?: EntryAutomation3Settings()

    /** How the panel opens for a show with [args] and [showFlags]. */
    fun opening(args: Bundle?, showFlags: Int): Entry3PanelOpening {
        val keys = args?.keySet()?.toSet().orEmpty()
        return entry3PanelOpening(own().assistantGestures, entry3AssistGesture(keys, showFlags))
    }

    /** With the side key's hold, a spoken question takes the screen along (Settings, off by default). */
    fun sideKeyTakesScreen(): Boolean = own().let { it.assistantGestures && it.sideKeyScreen }

    /** Whether password fields are left out and codes masked (on by default). */
    fun privacy(): Boolean = own().screenPrivacy

    /**
     * The screen, read once through Kyllene's accessibility service, while the fallback is on and the service is enabled;
     * null otherwise. Taken in the show itself, before the panel's window can cover the app.
     */
    fun snapshot(): List<ScreenItem>? {
        if (!own().screenReadFallback) return null
        return runCatching { Entry3ScreenReaderService.active?.snapshot() }.getOrNull()?.takeIf { it.isNotEmpty() }
    }
}

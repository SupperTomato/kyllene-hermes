package dev.hermeskotlin.android.widget

import android.app.ActivityOptions
import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.Context
import android.content.Intent
import android.hardware.display.DisplayManager
import android.view.Display
import android.widget.RemoteViews
import androidx.core.net.toUri
import dev.hermeskotlin.android.HeraldActivity
import dev.hermeskotlin.android.R

/**
 * The cover-screen widget for flip phones (Samsung's Flex Window on the Galaxy Z Flip): Call Hermes, Dictate and
 * New chat as three big buttons, to start talking without opening the phone. Samsung lists a widget in Settings ›
 * Cover screen › Widgets when its provider has `widgetCategory="keyguard"` and a `com.samsung.android.appwidget.provider`
 * meta-data with `display="sub_screen"` (res/xml/cover_widget_samsung.xml). Elsewhere it is an ordinary lock-screen
 * widget, and launchers that take keyguard widgets only show it there.
 *
 * A tap starts the app on the display the widget is on, as far as Android can tell ([launchDisplay]): on the cover
 * screen when the phone is closed, so the call or the dictation runs there; App lock and the phone's own lock still
 * ask first, as for the launcher shortcuts.
 */
class CoverWidget : AppWidgetProvider() {

    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) {
        ids.forEach { manager.updateAppWidget(it, views(context)) }
    }

    companion object {
        /** The buttons and where each one goes: the launcher shortcuts' `hermes://` links. */
        internal val ACTIONS = listOf(
            R.id.cover_widget_call to "hermes://voice-chat",
            R.id.cover_widget_dictate to "hermes://new-chat-voice",
            R.id.cover_widget_new_chat to "hermes://new-chat",
        )

        /** Request codes apart from the home-screen widget's (0..2 and 100). */
        private const val REQUEST_BASE = 200

        internal fun views(context: Context): RemoteViews =
            RemoteViews(context.packageName, R.layout.cover_widget).apply {
                val display = launchDisplay(context)
                ACTIONS.forEachIndexed { i, (id, link) -> setOnClickPendingIntent(id, link(context, link, REQUEST_BASE + i, display)) }
            }

        private fun link(context: Context, uri: String, code: Int, display: Int?): PendingIntent {
            val intent = Intent(Intent.ACTION_VIEW, uri.toUri(), context, HeraldActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
            val options = display?.let { ActivityOptions.makeBasic().setLaunchDisplayId(it).toBundle() }
            return PendingIntent.getActivity(context, code, intent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE, options)
        }

        /**
         * The cover screen's display, when the phone has one: Samsung numbers the Flex Window 1 (the main screen is
         * [Display.DEFAULT_DISPLAY]). Null on a phone without a second built-in display, so the tap opens where it is.
         */
        internal fun launchDisplay(context: Context): Int? {
            val displays = context.getSystemService(DisplayManager::class.java)?.displays.orEmpty()
            return coverDisplayOf(displays.map { it.displayId to it.isOwnScreen() })
        }

        /** A screen of the phone's own: not a presentation screen (HDMI, casting) and not another app's private one. */
        private fun Display.isOwnScreen(): Boolean = (flags and (Display.FLAG_PRESENTATION or Display.FLAG_PRIVATE)) == 0
    }
}

/**
 * Of the phone's displays (id, whether it is the phone's own screen), the flip's cover screen: [SAMSUNG_COVER_DISPLAY]
 * when it is one of the phone's own besides the main one. Anything else (a cast screen, a presentation) isn't.
 */
internal fun coverDisplayOf(displays: List<Pair<Int, Boolean>>): Int? =
    displays.firstOrNull { (id, own) -> id == SAMSUNG_COVER_DISPLAY && own }?.first

/** The display id Samsung gives the Flex Window (developer.samsung.com/galaxy-z/flex_window.html). */
internal const val SAMSUNG_COVER_DISPLAY = 1

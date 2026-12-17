package dev.hermeskotlin.android.proactive

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.view.View
import android.widget.RemoteViews
import dev.hermeskotlin.android.HeraldActivity
import dev.hermeskotlin.android.R
import dev.hermeskotlin.core.proactive.ProactiveStore
import dev.hermeskotlin.core.proactive.ProactiveWidgetSnapshot
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import org.koin.core.component.KoinComponent
import org.koin.core.component.inject

/**
 * The daily brief on the home screen: its headline and up to six rows (overdue ones in the warning colour), as the
 * Today page last read them. Drawn with plain RemoteViews; the app draws it again when it reads a new brief.
 */
class ProactiveBriefWidget : AppWidgetProvider(), KoinComponent {
    private val store: ProactiveStore by inject()
    private val scope: CoroutineScope by inject()

    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) {
        val pending = goAsync()
        scope.launch {
            try {
                val snapshot = store.widget()
                ids.forEach { manager.updateAppWidget(it, ProactiveWidgets.brief(context, snapshot)) }
            } finally {
                pending.finish()
            }
        }
    }
}

/** One pinned Home panel on the home screen (or the flip phone's cover screen): its title, glance line and age. */
class ProactivePanelWidget : AppWidgetProvider(), KoinComponent {
    private val store: ProactiveStore by inject()
    private val scope: CoroutineScope by inject()

    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) {
        val pending = goAsync()
        scope.launch {
            try {
                val snapshot = store.widget()
                ids.forEach { manager.updateAppWidget(it, ProactiveWidgets.panel(context, snapshot)) }
            } finally {
                pending.finish()
            }
        }
    }
}

object ProactiveWidgets {
    private val ROWS = intArrayOf(
        R.id.proactive_brief_row1, R.id.proactive_brief_row2, R.id.proactive_brief_row3,
        R.id.proactive_brief_row4, R.id.proactive_brief_row5, R.id.proactive_brief_row6,
    )

    /** Asks both widgets, wherever placed, to draw again from what's kept. */
    fun redrawAll(context: Context) {
        val manager = AppWidgetManager.getInstance(context)
        for (provider in listOf(ProactiveBriefWidget::class.java, ProactivePanelWidget::class.java)) {
            val ids = manager.getAppWidgetIds(ComponentName(context, provider))
            if (ids.isEmpty()) continue
            context.sendBroadcast(
                Intent(context, provider).setAction(AppWidgetManager.ACTION_APPWIDGET_UPDATE).putExtra(AppWidgetManager.EXTRA_APPWIDGET_IDS, ids),
            )
        }
    }

    private fun openApp(context: Context): PendingIntent = PendingIntent.getActivity(
        context,
        "proactive-widget".hashCode(),
        Intent(context, HeraldActivity::class.java).setAction(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )

    fun brief(context: Context, snapshot: ProactiveWidgetSnapshot?): RemoteViews =
        RemoteViews(context.packageName, R.layout.proactive_brief_widget).apply {
            setOnClickPendingIntent(R.id.proactive_brief_root, openApp(context))
            val rows = snapshot?.rows.orEmpty()
            setTextViewText(R.id.proactive_brief_headline, snapshot?.headline ?: context.getString(R.string.proactive_widget_brief_empty))
            ROWS.forEachIndexed { i, id ->
                val row = rows.getOrNull(i)
                if (row == null) {
                    setViewVisibility(id, View.GONE)
                } else {
                    setViewVisibility(id, View.VISIBLE)
                    setTextViewText(id, listOfNotNull(row.text, row.detail).joinToString("  ·  "))
                    setTextColor(id, context.getColor(if (row.warn) R.color.proactive_widget_warning else R.color.widget_text))
                }
            }
        }

    fun panel(context: Context, snapshot: ProactiveWidgetSnapshot?): RemoteViews =
        RemoteViews(context.packageName, R.layout.proactive_panel_widget).apply {
            setOnClickPendingIntent(R.id.proactive_panel_root, openApp(context))
            val panel = snapshot?.panel
            setTextViewText(R.id.proactive_panel_title, panel?.title ?: context.getString(R.string.proactive_widget_panel_empty))
            setTextViewText(R.id.proactive_panel_value, panel?.glance.orEmpty())
            val stale = panel?.stale(System.currentTimeMillis()) == true
            setTextViewText(R.id.proactive_panel_footer, if (stale) context.getString(R.string.proactive_widget_panel_stale) else panel?.subtitle.orEmpty())
            setFloat(R.id.proactive_panel_value, "setAlpha", if (stale) 0.55f else 1f)
        }
}

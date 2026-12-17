package dev.hermeskotlin.android.entry3

import android.app.AlarmManager
import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.SystemClock
import android.view.View
import android.widget.RemoteViews
import dev.hermeskotlin.android.HeraldActivity
import dev.hermeskotlin.android.R
import dev.hermeskotlin.core.bots.BotsApi
import dev.hermeskotlin.core.chat.AttentionTracker
import dev.hermeskotlin.core.connection.ConnectionState
import dev.hermeskotlin.core.connection.GatewayConnection
import dev.hermeskotlin.core.entry3.Entry3BotRow
import dev.hermeskotlin.core.entry3.entry3BotRows
import dev.hermeskotlin.core.settings.SettingsStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import org.koin.core.component.KoinComponent
import org.koin.core.component.inject
import org.koin.core.context.GlobalContext

/**
 * The bots on the home screen (R3-27-5, after hermes-os-android's wall widget, no licence: reimplemented without its
 * plugin): each bot as needing you, working or idle, from the roster and the chats waiting on the user. It redraws when
 * Android's inexact repeating alarm comes round (Settings › Triggers and shortcuts › Bot status widget: 30 min by
 * default; never waking the phone) and when the app sees a chat start or stop waiting on the user. It never opens a
 * connection itself: with none up, it shows what it last read, with its time.
 */
class Entry3BotWidget : AppWidgetProvider(), KoinComponent {
    private val scope: CoroutineScope by inject()

    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) {
        val pending = goAsync()
        scope.launch {
            try {
                redraw(context, ids)
            } finally {
                pending.finish()
            }
        }
    }

    override fun onEnabled(context: Context) = schedule(context)

    override fun onDisabled(context: Context) {
        context.getSystemService(AlarmManager::class.java)?.cancel(tick(context))
    }

    companion object {
        private val drawing = Mutex()
        private const val PREFS = "ea3_bot_widget"
        private val ROWS = intArrayOf(R.id.ea3_bot_row1, R.id.ea3_bot_row2, R.id.ea3_bot_row3, R.id.ea3_bot_row4, R.id.ea3_bot_row5, R.id.ea3_bot_row6)

        private fun ids(context: Context): IntArray =
            AppWidgetManager.getInstance(context).getAppWidgetIds(ComponentName(context, Entry3BotWidget::class.java))

        /** The inexact repeating alarm, at the interval Settings has, while a widget is placed. */
        fun schedule(context: Context) {
            val alarms = context.getSystemService(AlarmManager::class.java) ?: return
            if (ids(context).isEmpty()) return alarms.cancel(tick(context))
            val minutes = GlobalContext.getOrNull()?.getOrNull<SettingsStore>()?.settings?.value?.entryAutomation3?.botWidgetMinutes ?: 30
            val every = minutes.coerceIn(30, 24 * 60) * 60_000L
            // ELAPSED_REALTIME (no _WAKEUP): it waits for the phone to be awake anyway.
            alarms.setInexactRepeating(AlarmManager.ELAPSED_REALTIME, SystemClock.elapsedRealtime() + every, every, tick(context))
        }

        private fun tick(context: Context): PendingIntent = PendingIntent.getBroadcast(
            context, 7320,
            Intent(context, Entry3BotWidget::class.java).setAction(AppWidgetManager.ACTION_APPWIDGET_UPDATE),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )

        /** Reads the roster once (only over a connection already up) and draws every placed widget. */
        suspend fun redraw(context: Context, only: IntArray? = null) {
            val ids = only?.takeIf { it.isNotEmpty() } ?: ids(context)
            if (ids.isEmpty()) return
            drawing.withLock {
                val koin = GlobalContext.getOrNull()
                val connected = koin?.getOrNull<GatewayConnection>()?.state?.value is ConnectionState.Connected
                val fresh = if (connected) readRows(koin?.getOrNull(), koin?.getOrNull()) else null
                val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                if (fresh != null) prefs.edit().putString("rows", encode(fresh)).putLong("at", System.currentTimeMillis()).apply()
                val rows = fresh ?: decode(prefs.getString("rows", null))
                val at = prefs.getLong("at", 0L)
                val manager = AppWidgetManager.getInstance(context)
                ids.forEach { manager.updateAppWidget(it, views(context, rows, if (fresh != null) 0L else at)) }
            }
        }

        private suspend fun readRows(bots: BotsApi?, attention: AttentionTracker?): List<Entry3BotRow>? {
            bots ?: return null
            val roster = withTimeoutOrNull(10_000) { runCatching { bots.roster() }.getOrNull() } ?: return null
            val waiting = attention?.waiting?.value?.keys.orEmpty()
            return entry3BotRows(roster.bots, waiting, System.currentTimeMillis() / 1000.0)
        }

        private fun encode(rows: List<Entry3BotRow>): String =
            rows.joinToString("\n") { listOf(it.name, it.label, it.state.name).joinToString("\t") { s -> s.replace('\t', ' ').replace('\n', ' ') } }

        private fun decode(raw: String?): List<Entry3BotRow> = raw.orEmpty().lines().mapNotNull { line ->
            val parts = line.split('\t')
            if (parts.size != 3) null else Entry3BotRow(parts[0], parts[1], Entry3BotRow.State.entries.firstOrNull { it.name == parts[2] } ?: Entry3BotRow.State.Idle)
        }

        private fun views(context: Context, rows: List<Entry3BotRow>, staleSince: Long): RemoteViews =
            RemoteViews(context.packageName, R.layout.ea3_bot_widget).apply {
                setOnClickPendingIntent(R.id.ea3_bot_root, open(context, null))
                setViewVisibility(R.id.ea3_bot_empty, if (rows.isEmpty()) View.VISIBLE else View.GONE)
                ROWS.forEachIndexed { i, id ->
                    val row = rows.getOrNull(i)
                    if (row == null) {
                        setViewVisibility(id, View.GONE)
                        return@forEachIndexed
                    }
                    setViewVisibility(id, View.VISIBLE)
                    val state = context.getString(
                        when (row.state) {
                            Entry3BotRow.State.NeedsYou -> R.string.ea3_bot_needs_you
                            Entry3BotRow.State.Working -> R.string.ea3_bot_working
                            Entry3BotRow.State.Idle -> R.string.ea3_bot_idle
                        },
                    )
                    val mark = when (row.state) {
                        Entry3BotRow.State.NeedsYou -> "● "
                        Entry3BotRow.State.Working -> "◐ "
                        Entry3BotRow.State.Idle -> "○ "
                    }
                    setTextViewText(id, "$mark${row.label}  ·  $state")
                    setTextColor(id, context.getColor(if (row.state == Entry3BotRow.State.NeedsYou) R.color.proactive_widget_warning else R.color.widget_text))
                    setOnClickPendingIntent(id, open(context, row.name))
                }
                val footer = if (staleSince > 0) {
                    context.getString(R.string.ea3_bot_as_of, android.text.format.DateFormat.getTimeFormat(context).format(java.util.Date(staleSince)))
                } else {
                    ""
                }
                setTextViewText(R.id.ea3_bot_footer, footer)
                setViewVisibility(R.id.ea3_bot_footer, if (footer.isEmpty()) View.GONE else View.VISIBLE)
            }

        private fun open(context: Context, bot: String?): PendingIntent {
            val intent = if (bot == null) {
                Intent(context, HeraldActivity::class.java).setAction(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
            } else {
                Intent(Intent.ACTION_VIEW, Uri.parse("hermes://bot/" + Uri.encode(bot)), context, HeraldActivity::class.java)
                    .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
            }
            return PendingIntent.getActivity(context, ("ea3bot:" + bot).hashCode(), intent, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        }
    }
}

package dev.hermeskotlin.android.widget

import android.app.Application
import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.view.View
import android.widget.RemoteViews
import dev.hermeskotlin.android.LunaActivity
import dev.hermeskotlin.android.R
import dev.hermeskotlin.core.chat.AttentionTracker
import dev.hermeskotlin.core.connection.ConnectionState
import dev.hermeskotlin.core.connection.GatewayConnection
import dev.hermeskotlin.core.cron.CronApi
import dev.hermeskotlin.core.gateway.GatewayRepository
import dev.hermeskotlin.core.gateway.GatewayUrl
import dev.hermeskotlin.core.kanban4.Kanban4Api
import dev.hermeskotlin.core.network.ApiResult
import dev.hermeskotlin.core.sessions.SessionListFilter
import dev.hermeskotlin.core.sessions.SessionsApi
import dev.hermeskotlin.core.settings.SettingsStore
import dev.hermeskotlin.core.widgets4.WORDS_FAILED
import dev.hermeskotlin.core.widgets4.WORDS_NEEDS_YOU
import dev.hermeskotlin.core.widgets4.WORDS_NEXT
import dev.hermeskotlin.core.widgets4.WORDS_PAUSED
import dev.hermeskotlin.core.widgets4.Widgets4Counts
import dev.hermeskotlin.core.widgets4.Widgets4Kind
import dev.hermeskotlin.core.widgets4.Widgets4Mark
import dev.hermeskotlin.core.widgets4.Widgets4Row
import dev.hermeskotlin.core.widgets4.Widgets4Snapshot
import dev.hermeskotlin.core.widgets4.widgets4Chats
import dev.hermeskotlin.core.widgets4.widgets4Now
import dev.hermeskotlin.core.widgets4.widgets4Scheduled
import dev.hermeskotlin.core.widgets4.widgets4Tasks
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import org.koin.core.Koin
import org.koin.core.component.KoinComponent
import org.koin.core.component.inject
import org.koin.core.context.GlobalContext

/**
 * The four status widgets (upstream PR #412's Now, Chats, Tasks and Scheduled), drawn like the bot status widget beside
 * them. They read the gateway only over a connection the app already has up (never opening one themselves): when the
 * app sees fresh data, and when Android's own update comes round (`updatePeriodMillis`, 30 minutes, its floor). With
 * none up, each shows what it last read, with its time. Home screen only (no lock screen, no cover screen); with App lock
 * on they show counts and no titles.
 */
abstract class Widgets4Provider(private val kind: Widgets4Kind) : AppWidgetProvider(), KoinComponent {
    private val scope: CoroutineScope by inject()

    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) {
        val pending = goAsync()
        scope.launch {
            try {
                Widgets4.redraw(context, setOf(kind))
            } finally {
                pending.finish()
            }
        }
    }

    /** The last of this kind removed: what it saved goes too. */
    override fun onDisabled(context: Context) = Widgets4.forget(context, kind)
}

class NowWidget4 : Widgets4Provider(Widgets4Kind.Now)
class ChatsWidget4 : Widgets4Provider(Widgets4Kind.Chats)
class TasksWidget4 : Widgets4Provider(Widgets4Kind.Tasks)
class ScheduledWidget4 : Widgets4Provider(Widgets4Kind.Scheduled)

object Widgets4 {
    private const val PREFS = "widgets4"
    private val drawing = Mutex()
    private val ROWS = intArrayOf(R.id.w4_row1, R.id.w4_row2, R.id.w4_row3, R.id.w4_row4, R.id.w4_row5, R.id.w4_row6)

    private fun provider(kind: Widgets4Kind): Class<out AppWidgetProvider> = when (kind) {
        Widgets4Kind.Now -> NowWidget4::class.java
        Widgets4Kind.Chats -> ChatsWidget4::class.java
        Widgets4Kind.Tasks -> TasksWidget4::class.java
        Widgets4Kind.Scheduled -> ScheduledWidget4::class.java
    }

    private fun ids(context: Context, kind: Widgets4Kind): IntArray =
        context.getSystemService(AppWidgetManager::class.java)?.getAppWidgetIds(ComponentName(context, provider(kind))) ?: IntArray(0)

    /**
     * Keeps the placed widgets current while the app runs: on connecting, and when a chat starts or stops waiting on
     * the user. Does nothing (reads nothing) while no widget of this kind is placed.
     */
    @OptIn(FlowPreview::class)
    fun start(app: Application, koin: Koin) {
        val scope = koin.get<CoroutineScope>()
        scope.launch {
            koin.get<GatewayConnection>().state.map { it is ConnectionState.Connected }.distinctUntilChanged().collect { if (it) redraw(app) }
        }
        scope.launch {
            koin.getOrNull<AttentionTracker>()?.waiting?.map { it.keys }?.distinctUntilChanged()?.debounce(3_000)?.collect { redraw(app, setOf(Widgets4Kind.Now, Widgets4Kind.Chats)) }
        }
    }

    fun forget(context: Context, kind: Widgets4Kind) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().remove(kind.name).apply()
    }

    /** Reads (over a connection already up) what the placed widgets of [kinds] need, saves it and draws them. */
    suspend fun redraw(context: Context, kinds: Set<Widgets4Kind> = Widgets4Kind.entries.toSet()) {
        val placed = kinds.filter { ids(context, it).isNotEmpty() }
        if (placed.isEmpty()) return
        drawing.withLock {
            val koin = GlobalContext.getOrNull()
            val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            // Signed out of every gateway: nothing saved may outlive it.
            val signedIn = runCatching { koin?.getOrNull<GatewayRepository>()?.all()?.gateways?.isNotEmpty() }.getOrNull() ?: true
            if (!signedIn) prefs.edit().clear().apply()
            val fresh = if (signedIn) read(koin, placed.toSet()) else emptyMap()
            fresh.forEach { (kind, snapshot) -> prefs.edit().putString(kind.name, snapshot.encode()).apply() }
            val locked = koin?.getOrNull<SettingsStore>()?.settings?.value?.appLock == true
            val manager = context.getSystemService(AppWidgetManager::class.java) ?: return
            for (kind in placed) {
                val shown = fresh[kind] ?: Widgets4Snapshot.decode(prefs.getString(kind.name, null))
                val views = views(context, kind, shown, stale = fresh[kind] == null, locked = locked)
                ids(context, kind).forEach { manager.updateAppWidget(it, views) }
            }
        }
    }

    /** Fresh snapshots of [kinds] (Now needs the other three's data); empty with no connection up. */
    private suspend fun read(koin: Koin?, kinds: Set<Widgets4Kind>): Map<Widgets4Kind, Widgets4Snapshot> {
        koin ?: return emptyMap()
        val url = (koin.getOrNull<GatewayConnection>()?.state?.value as? ConnectionState.Connected)?.gateway ?: return emptyMap()
        val now = System.currentTimeMillis()
        val wantChats = Widgets4Kind.Chats in kinds || Widgets4Kind.Now in kinds
        val wantTasks = Widgets4Kind.Tasks in kinds || Widgets4Kind.Now in kinds
        val wantJobs = Widgets4Kind.Scheduled in kinds || Widgets4Kind.Now in kinds
        val chats = if (wantChats) readChats(koin, url, now) else null
        val tasks = if (wantTasks) readTasks(koin, url, now) else null
        val jobs = if (wantJobs) readJobs(koin, url, now) else null
        val out = mutableMapOf<Widgets4Kind, Widgets4Snapshot>()
        chats?.let { out[Widgets4Kind.Chats] = it }
        tasks?.let { out[Widgets4Kind.Tasks] = it }
        jobs?.let { out[Widgets4Kind.Scheduled] = it }
        if (Widgets4Kind.Now in kinds && (chats != null || tasks != null || jobs != null)) out[Widgets4Kind.Now] = widgets4Now(chats, tasks, jobs, now)
        return out.filterKeys { it in kinds }
    }

    private suspend fun readChats(koin: Koin, url: GatewayUrl, now: Long): Widgets4Snapshot? {
        val api = koin.getOrNull<SessionsApi>() ?: return null
        val page = when (val read = withTimeoutOrNull(READ_MS) { api.list(url, limit = 12, filter = SessionListFilter.Recent) }) {
            is ApiResult.Success -> read.value
            else -> return null
        }
        val waiting = koin.getOrNull<AttentionTracker>()?.waiting?.value?.keys.orEmpty()
        return widgets4Chats(page.sessions, waiting, now / 1000.0, now)
    }

    private suspend fun readTasks(koin: Koin, url: GatewayUrl, now: Long): Widgets4Snapshot? {
        val api = koin.getOrNull<Kanban4Api>() ?: return null
        return when (val board = withTimeoutOrNull(READ_MS) { api.board(url, null, null) }) {
            is ApiResult.Success -> widgets4Tasks(board.value, now)
            // No kanban plugin on this gateway: the widget says so.
            is ApiResult.Failed -> if (board.status == 404) widgets4Tasks(null, now) else null
            else -> null
        }
    }

    private suspend fun readJobs(koin: Koin, url: GatewayUrl, now: Long): Widgets4Snapshot? {
        val api = koin.getOrNull<CronApi>() ?: return null
        val jobs = when (val read = withTimeoutOrNull(READ_MS) { api.jobs(url) }) {
            is ApiResult.Success -> read.value
            else -> return null
        }
        return widgets4Scheduled(jobs, now)
    }

    private fun views(context: Context, kind: Widgets4Kind, snapshot: Widgets4Snapshot?, stale: Boolean, locked: Boolean): RemoteViews =
        RemoteViews(context.packageName, R.layout.widgets4_widget).apply {
            setTextViewText(R.id.w4_title, context.getString(title(kind)))
            setOnClickPendingIntent(R.id.w4_root, open(context, null, kind.name))
            val counts = snapshot?.let { counts(context, it) }.orEmpty()
            setTextViewText(R.id.w4_counts, counts)
            setViewVisibility(R.id.w4_counts, if (counts.isEmpty()) View.GONE else View.VISIBLE)
            val rows = if (locked) emptyList() else snapshot?.rows.orEmpty()
            val empty = when {
                locked -> context.getString(R.string.w4_locked)
                snapshot == null -> context.getString(R.string.w4_waiting)
                !snapshot.available -> context.getString(R.string.w4_no_kanban)
                rows.isEmpty() -> context.getString(if (kind == Widgets4Kind.Now) R.string.w4_quiet else R.string.w4_empty)
                else -> ""
            }
            setTextViewText(R.id.w4_empty, empty)
            setViewVisibility(R.id.w4_empty, if (empty.isEmpty()) View.GONE else View.VISIBLE)
            ROWS.forEachIndexed { i, id ->
                val row = rows.getOrNull(i)
                if (row == null) {
                    setViewVisibility(id, View.GONE)
                    return@forEachIndexed
                }
                setViewVisibility(id, View.VISIBLE)
                setTextViewText(id, line(context, row))
                setTextColor(id, context.getColor(if (row.mark == Widgets4Mark.NeedsYou || row.mark == Widgets4Mark.Failed) R.color.proactive_widget_warning else R.color.widget_text))
                setOnClickPendingIntent(id, open(context, row.link, "${kind.name}:$i"))
            }
            val at = snapshot?.savedAt ?: 0L
            val footer = if (stale && at > 0) context.getString(R.string.w4_as_of, android.text.format.DateFormat.getTimeFormat(context).format(java.util.Date(at))) else ""
            setTextViewText(R.id.w4_footer, footer)
            setViewVisibility(R.id.w4_footer, if (footer.isEmpty()) View.GONE else View.VISIBLE)
        }

    private fun title(kind: Widgets4Kind): Int = when (kind) {
        Widgets4Kind.Now -> R.string.w4_now_label
        Widgets4Kind.Chats -> R.string.w4_chats_label
        Widgets4Kind.Tasks -> R.string.w4_tasks_label
        Widgets4Kind.Scheduled -> R.string.w4_scheduled_label
    }

    private fun counts(context: Context, s: Widgets4Snapshot): String {
        fun n(key: String) = s.counts[key] ?: 0
        return when (s.kind) {
            Widgets4Kind.Now -> context.getString(R.string.w4_counts_now, n(Widgets4Counts.NEEDS_YOU), n(Widgets4Counts.RUNNING))
            Widgets4Kind.Chats -> if (n(Widgets4Counts.NEEDS_YOU) > 0) context.getString(R.string.w4_counts_chats, n(Widgets4Counts.NEEDS_YOU)) else ""
            Widgets4Kind.Tasks -> if (!s.available) "" else context.getString(
                R.string.w4_counts_tasks, n(Widgets4Counts.RUNNING), n(Widgets4Counts.BLOCKED), n(Widgets4Counts.REVIEW), n(Widgets4Counts.READY),
            )
            Widgets4Kind.Scheduled -> context.getString(R.string.w4_counts_scheduled, n(Widgets4Counts.ACTIVE), n(Widgets4Counts.FAILED))
        }
    }

    private fun line(context: Context, row: Widgets4Row): String {
        val mark = when (row.mark) {
            Widgets4Mark.NeedsYou -> "● "
            Widgets4Mark.Failed -> "✕ "
            Widgets4Mark.Running -> "◐ "
            Widgets4Mark.Waiting -> "○ "
            Widgets4Mark.Plain -> ""
        }
        val words = row.words?.let { words(context, it) }
        val detail = listOfNotNull(words, row.detail.takeIf { it.isNotBlank() }).joinToString(" · ")
        return if (detail.isEmpty()) "$mark${row.title}" else "$mark${row.title}  ·  $detail"
    }

    private fun words(context: Context, key: String): String? = when {
        key == WORDS_NEEDS_YOU -> context.getString(R.string.w4_needs_you)
        key == WORDS_FAILED -> context.getString(R.string.w4_failed)
        key == WORDS_PAUSED -> context.getString(R.string.w4_paused)
        key == WORDS_NEXT -> context.getString(R.string.w4_next)
        key.startsWith("lane:") -> when (key.removePrefix("lane:")) {
            "blocked" -> context.getString(R.string.w4_lane_blocked)
            "review" -> context.getString(R.string.w4_lane_review)
            "running" -> context.getString(R.string.w4_lane_running)
            "ready" -> context.getString(R.string.w4_lane_ready)
            else -> null
        }
        else -> null
    }

    private fun open(context: Context, link: String?, key: String): PendingIntent {
        val intent = if (link == null) {
            Intent(context, LunaActivity::class.java).setAction(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        } else {
            Intent(Intent.ACTION_VIEW, Uri.parse(link), context, LunaActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        }
        return PendingIntent.getActivity(context, ("w4:$key").hashCode(), intent, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
    }

    private const val READ_MS = 8_000L
}

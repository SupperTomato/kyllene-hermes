package dev.hermeskotlin.android.notify

import android.annotation.SuppressLint
import android.app.Notification
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.graphics.drawable.Icon
import android.os.Build
import androidx.annotation.RequiresApi
import androidx.core.app.NotificationChannelCompat
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import dev.hermeskotlin.android.R
import dev.hermeskotlin.core.notify3.Notify3DailyCount
import dev.hermeskotlin.core.notify3.Notify3Digest
import dev.hermeskotlin.core.notify3.Notify3Held
import dev.hermeskotlin.core.notify3.Notify3Kind
import dev.hermeskotlin.core.notify3.Notify3Policy
import dev.hermeskotlin.core.notify3.Notify3QuietMode
import dev.hermeskotlin.core.notify3.Notify3Verdict
import dev.hermeskotlin.core.settings.AppSettings
import dev.hermeskotlin.core.settings.SettingsStore
import java.time.LocalDate
import java.time.LocalTime
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

/**
 * The round-3 notification rules, applied to every notification [ChatNotifications] posts and to this area's own:
 * the categories (a switched-off one isn't shown), quiet hours (silent, or held for a "while you were away" digest
 * at their end, approvals and questions always getting through), the daily cap (silent after it), hiding what a
 * notification says, and a bot's message as a conversation bubble. With every setting at its default, a notification
 * goes out exactly as it came.
 */
class Notify3Gate(
    private val context: Context,
    private val settings: SettingsStore,
    private val digest: Notify3Digest,
    private val clock: () -> Long = System::currentTimeMillis,
) {
    private val manager = NotificationManagerCompat.from(context)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val daily = Notify3DailyCount()
    private var digestTimer: Job? = null

    private fun str(id: Int, vararg args: Any): String = context.getString(id, *args)

    /** Makes this area's channels, and keeps the digest's timer in step with the setting. */
    fun start() {
        createChannels()
        scope.launch {
            settings.settings.filterNotNull().map { it.notifyQuietMode to (it.quietFrom to it.quietUntil) }.distinctUntilChanged()
                .collect { scheduleDigest() }
        }
    }

    /** The channels this area posts in; made again after a language change, like [ChatNotifications.createChannels]. */
    fun createChannels() {
        manager.createNotificationChannelsCompat(
            listOf(
                NotificationChannelCompat.Builder(CHANNEL_SYSTEM, NotificationManagerCompat.IMPORTANCE_DEFAULT)
                    .setName(str(R.string.notify3_channel_system)).setShowBadge(false).build(),
                NotificationChannelCompat.Builder(CHANNEL_SUBAGENTS, NotificationManagerCompat.IMPORTANCE_DEFAULT)
                    .setName(str(R.string.notify3_channel_subagents)).build(),
                NotificationChannelCompat.Builder(CHANNEL_KANBAN, NotificationManagerCompat.IMPORTANCE_HIGH)
                    .setName(str(R.string.notify3_channel_kanban)).build(),
                NotificationChannelCompat.Builder(CHANNEL_QUEUED, NotificationManagerCompat.IMPORTANCE_LOW)
                    .setName(str(R.string.notify3_channel_queued)).setShowBadge(false).build(),
                NotificationChannelCompat.Builder(CHANNEL_DIGEST, NotificationManagerCompat.IMPORTANCE_DEFAULT)
                    .setName(str(R.string.notify3_channel_digest)).build(),
                NotificationChannelCompat.Builder(CHANNEL_HOOKS, NotificationManagerCompat.IMPORTANCE_HIGH)
                    .setName(str(R.string.notify3_channel_hooks)).build(),
            ),
        )
        dev.hermeskotlin.android.proactive.ProactiveNotify.createChannel(context)
    }

    /**
     * What [ChatNotifications] posts as [id]: the notification to show (changed or not), or null to show nothing
     * now (its category is off, or it's held for the digest).
     */
    fun filter(tag: String?, id: Int, notification: Notification): Notification? {
        if (id == LIVE_UPDATE_ID) return if (settings.settings.value?.notifyHideContent == true) liveHidden(notification) else notification
        val kind = kindOf(id) ?: return notification
        // A check-in's or the brief's run: its own category and channel (proactive/ProactiveAndroid.kt).
        if (id == ChatNotifications.INBOX_ID) dev.hermeskotlin.android.proactive.ProactiveNotify.kindOf(notification)?.let { own ->
            return apply(own, tag, dev.hermeskotlin.android.proactive.ProactiveNotify.onOwnChannel(context, notification))
        }
        return apply(kind, tag, notification)
    }

    /** Posts one of this area's own notifications through the same rules; false when nothing was shown. */
    @SuppressLint("MissingPermission") // canPost is checked.
    fun post(kind: Notify3Kind, tag: String?, id: Int, notification: Notification): Boolean {
        if (!canPost()) return false
        val shown = apply(kind, tag, notification) ?: return false
        manager.notify(tag, id, shown)
        return true
    }

    fun cancel(tag: String?, id: Int) = manager.cancel(tag, id)

    fun canPost(): Boolean = manager.areNotificationsEnabled() && (
        Build.VERSION.SDK_INT < 33 ||
            ContextCompat.checkSelfPermission(context, android.Manifest.permission.POST_NOTIFICATIONS) == android.content.pm.PackageManager.PERMISSION_GRANTED
        )

    private fun apply(kind: Notify3Kind, tag: String?, notification: Notification): Notification? {
        val prefs = settings.settings.value ?: return notification
        val now = LocalTime.now()
        val day = LocalDate.now().toEpochDay()
        val verdict = Notify3Policy.decide(prefs, kind, now.hour * 60 + now.minute, daily.today(day))
        when (verdict) {
            Notify3Verdict.Drop -> return null
            Notify3Verdict.Hold -> {
                hold(kind, tag, notification)
                return null
            }
            else -> Unit
        }
        if (kind != Notify3Kind.Request && kind != Notify3Kind.Test) daily.told(day)
        var shown = notification
        if (prefs.notifyHideContent && kind in CONTENTFUL) shown = hidden(shown, kind)
        if (verdict == Notify3Verdict.Silent) shown = silent(shown)
        if (prefs.notifyBubbles && kind == Notify3Kind.Bot && !prefs.notifyHideContent && Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            shown = bubbled(shown, tag)
        }
        return shown
    }

    private fun hold(kind: Notify3Kind, tag: String?, notification: Notification) {
        val extras = notification.extras
        val title = extras.getCharSequence(Notification.EXTRA_CONVERSATION_TITLE)?.toString()
            ?: extras.getCharSequence(Notification.EXTRA_TITLE)?.toString()
            ?: str(R.string.app_name)
        val text = extras.getCharSequence(Notification.EXTRA_BIG_TEXT)?.toString()
            ?: extras.getCharSequence(Notification.EXTRA_TEXT)?.toString()
            ?: ""
        scope.launch {
            digest.hold(Notify3Held(kind.name, title, text.take(MAX_HELD_TEXT), clock(), chat = tag))
            scheduleDigest()
        }
    }

    /** Waits for the end of quiet hours, then tells what was held, as one notification. */
    private fun scheduleDigest() {
        digestTimer?.cancel()
        digestTimer = scope.launch {
            val prefs = settings.settings.value ?: return@launch
            val now = LocalTime.now()
            val wait = Notify3Policy.minutesUntilQuietEnds(prefs, now.hour * 60 + now.minute)
                ?.takeIf { prefs.notifyQuietMode == Notify3QuietMode.Digest }
            if (wait != null) delay(wait * 60_000L - now.second * 1_000L + 1_000L)
            postDigest(settings.settings.value ?: prefs)
        }
    }

    /** Tells what quiet hours held, once they're over; nothing when nothing was held. Also on start-up and after a change. */
    @SuppressLint("MissingPermission") // canPost is checked.
    private suspend fun postDigest(prefs: AppSettings) {
        val now = LocalTime.now()
        if (!Notify3Policy.digestDue(prefs, now.hour * 60 + now.minute)) return
        val held = digest.take()
        if (held.isEmpty() || !canPost()) return
        val lines = Notify3Digest.lines(held)
        val style = NotificationCompat.InboxStyle().also { s -> lines.forEach { s.addLine(it) } }
        if (held.size > lines.size) style.setSummaryText(str(R.string.notify3_digest_more, held.size - lines.size))
        val hide = prefs.notifyHideContent
        val notification = NotificationCompat.Builder(context, CHANNEL_DIGEST)
            .setSmallIcon(R.drawable.ic_notification)
            .setColor(ContextCompat.getColor(context, R.color.notification_accent))
            .setContentTitle(str(R.string.notify3_digest_title))
            .setContentText(context.resources.getQuantityString(R.plurals.notify3_digest_text, held.size, held.size))
            .apply { if (!hide) setStyle(style) }
            .setContentIntent(openApp())
            .setAutoCancel(true)
            .setCategory(NotificationCompat.CATEGORY_RECOMMENDATION)
            .build()
        manager.notify(null, DIGEST_ID, notification)
    }

    private fun openApp(): PendingIntent = PendingIntent.getActivity(
        context, DIGEST_ID,
        Intent(context, dev.hermeskotlin.android.HeraldActivity::class.java).setAction(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
            .setFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )

    /**
     * Says only that something arrived: no chat or bot name, no text, no picture, no conversation; the tap still
     * opens it. A request loses its buttons too (Approve on a command that isn't shown is a blind yes).
     */
    private fun hidden(notification: Notification, kind: Notify3Kind): Notification {
        val title = str(if (kind == Notify3Kind.Request) R.string.notify3_hidden_request else R.string.notify3_hidden_title)
        val builder = Notification.Builder.recoverBuilder(context, notification)
            .setContentTitle(title)
            .setContentText(str(R.string.notify3_hidden_text))
            .setStyle(null)
            .setSubText(null)
            .setLargeIcon(null as Icon?)
            .setNumber(0)
        builder.setShortcutId(null)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) builder.setBubbleMetadata(null)
        if (kind == Notify3Kind.Request) builder.setActions()
        return builder.build().apply {
            // What the gateway sent stays out of the extras too, where a watch or a notification listener reads.
            extras.remove(Notification.EXTRA_MESSAGES)
            extras.remove(Notification.EXTRA_HISTORIC_MESSAGES)
            extras.remove(Notification.EXTRA_BIG_TEXT)
            extras.remove(Notification.EXTRA_CONVERSATION_TITLE)
        }
    }

    /** The running-chat Live Update without the chat's name or face. */
    private fun liveHidden(notification: Notification): Notification =
        Notification.Builder.recoverBuilder(context, notification)
            .setContentText(str(R.string.notify3_hidden_live))
            .setLargeIcon(null as Icon?)
            .build()

    /** Shown without a sound or a buzz, as NotificationCompat's setSilent does: a group whose summary alone alerts. */
    private fun silent(notification: Notification): Notification =
        Notification.Builder.recoverBuilder(context, notification)
            .setGroup(SILENT_GROUP)
            .setGroupAlertBehavior(Notification.GROUP_ALERT_SUMMARY)
            .build()

    /**
     * A bot's conversation notification that can float as a bubble (Android 11+): the chat opens in
     * [Notify3BubbleActivity], 600 dp high. Android requires the notification's long-lived conversation shortcut and
     * person, which bot notifications carry already ([BotShortcuts]); without them it's left as it is.
     */
    @RequiresApi(Build.VERSION_CODES.R)
    private fun bubbled(notification: Notification, bot: String?): Notification {
        if (notification.shortcutId == null || bot == null) return notification
        val intent = Intent(context, Notify3BubbleActivity::class.java)
            .setAction(Intent.ACTION_VIEW)
            .setData(android.net.Uri.parse("hermes://bot/${android.net.Uri.encode(bot)}"))
            .putExtra(ChatNotifications.EXTRA_OPEN_BOT, bot)
        // Bubbles need a mutable intent: Android fills in how the bubble was opened.
        val pending = PendingIntent.getActivity(context, "bubble:$bot".hashCode(), intent, PendingIntent.FLAG_MUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val icon = notification.getLargeIcon() ?: Icon.createWithResource(context, R.drawable.ic_notification)
        val metadata = Notification.BubbleMetadata.Builder(pending, icon)
            .setDesiredHeight(BUBBLE_HEIGHT_DP)
            .setSuppressNotification(false)
            .build()
        return Notification.Builder.recoverBuilder(context, notification).setBubbleMetadata(metadata).build()
    }

    companion object {
        const val CHANNEL_SYSTEM = "notify3_system"
        const val CHANNEL_SUBAGENTS = "notify3_subagents"
        const val CHANNEL_KANBAN = "notify3_kanban"
        const val CHANNEL_QUEUED = "notify3_queued"
        const val CHANNEL_DIGEST = "notify3_digest"
        const val CHANNEL_HOOKS = "notify3_hooks"

        /** This area's notification ids, apart from [ChatNotifications]'s (1 to 11, 73). */
        const val SYSTEM_ID = 301
        const val SUBAGENT_ID = 302
        const val KANBAN_ID = 303
        const val QUEUED_ID = 304
        const val DIGEST_ID = 305
        const val HOOK_ID = 306

        private const val SILENT_GROUP = "notify3.silent"

        /** [ChatNotifications]' running-chat Live Update. */
        private const val LIVE_UPDATE_ID = 73
        private const val BUBBLE_HEIGHT_DP = 600
        private const val MAX_HELD_TEXT = 400

        /** The kinds whose words hiding takes out. */
        private val CONTENTFUL = setOf(
            Notify3Kind.Reply, Notify3Kind.Request, Notify3Kind.Bot, Notify3Kind.Room, Notify3Kind.Automation,
            Notify3Kind.Subagent, Notify3Kind.Kanban, Notify3Kind.Queued, Notify3Kind.CheckIn, Notify3Kind.ScreenUse,
        )

        /** What [ChatNotifications] posts under [id] is about; null for what the rules leave alone (ongoing, calls). */
        fun kindOf(id: Int): Notify3Kind? = when (id) {
            ChatNotifications.REPLY_ID -> Notify3Kind.Reply
            ChatNotifications.REQUEST_ID -> Notify3Kind.Request
            ChatNotifications.BOT_ID -> Notify3Kind.Bot
            ChatNotifications.ROOM_ID -> Notify3Kind.Room
            ChatNotifications.INBOX_ID -> Notify3Kind.Automation
            ChatNotifications.PUSH_TEST_ID -> Notify3Kind.Test
            else -> null
        }
    }
}

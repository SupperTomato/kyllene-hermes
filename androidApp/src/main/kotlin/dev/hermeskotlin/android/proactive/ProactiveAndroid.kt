package dev.hermeskotlin.android.proactive

import android.app.Notification
import android.content.Context
import android.os.Build
import androidx.core.app.NotificationChannelCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.pm.ShortcutInfoCompat
import androidx.core.content.pm.ShortcutManagerCompat
import androidx.core.graphics.drawable.IconCompat
import dev.hermeskotlin.android.R
import dev.hermeskotlin.core.notify3.Notify3Kind
import dev.hermeskotlin.core.proactive.ProactiveBriefJob
import dev.hermeskotlin.ui.proactive.ProactivePlatform
import org.koin.android.ext.koin.androidContext
import org.koin.dsl.module

/** The phone's side of the proactive pages: running and pinning mini-apps, drawing the widgets again. */
class AndroidProactivePlatform(private val context: Context) : ProactivePlatform {
    override fun runApp(id: String) {
        context.startActivity(MiniAppActivity.intent(context, id).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK))
    }

    /** Asks the launcher, through Android's own pin prompt, for an icon that opens mini-app [id]. */
    override fun pinApp(id: String, title: String): Boolean {
        if (!ShortcutManagerCompat.isRequestPinShortcutSupported(context)) return false
        val shortcut = ShortcutInfoCompat.Builder(context, "mini-app-$id")
            .setShortLabel(title.take(24).ifBlank { "App" })
            .setLongLabel(title.take(60).ifBlank { "App" })
            .setIcon(IconCompat.createWithResource(context, R.mipmap.ic_launcher))
            .setIntent(MiniAppActivity.intent(context, id))
            .build()
        return ShortcutManagerCompat.requestPinShortcut(context, shortcut, null)
    }

    override fun refreshWidgets() = ProactiveWidgets.redrawAll(context)
}

/** The Android app's proactive objects; added to the app's modules. */
val proactiveAndroidModule = module {
    single<ProactivePlatform> { AndroidProactivePlatform(androidContext()) }
}

/**
 * Check-ins and the brief are a notification category of their own, under the round-3 rules (Notify3Gate): its own
 * switch and channel, quiet hours and the daily cap. A cron run's notification is one of theirs when its title is the
 * job's name, as [ProactiveBriefJob] and the check-in jobs are named.
 */
object ProactiveNotify {
    const val CHANNEL = "proactive_checkins"

    /** The category of the Inbox notification [notification], when it is a check-in's or the brief's; else null. */
    fun kindOf(notification: Notification): Notify3Kind? {
        val title = notification.extras?.getCharSequence(Notification.EXTRA_TITLE)?.toString() ?: return null
        return if (title.startsWith(CHECK_IN_PREFIX) || title == ProactiveBriefJob.NAME) Notify3Kind.CheckIn else null
    }

    /** [notification] moved to the check-ins channel (Android 8 and later read the channel from the notification). */
    fun onOwnChannel(context: Context, notification: Notification): Notification {
        if (Build.VERSION.SDK_INT < 26) return notification
        return Notification.Builder.recoverBuilder(context, notification).setChannelId(CHANNEL).build()
    }

    fun createChannel(context: Context) {
        NotificationManagerCompat.from(context).createNotificationChannel(
            NotificationChannelCompat.Builder(CHANNEL, NotificationManagerCompat.IMPORTANCE_DEFAULT)
                .setName(context.getString(R.string.proactive_channel_checkins))
                .setDescription(context.getString(R.string.proactive_channel_checkins_detail))
                .build(),
        )
    }

    private const val CHECK_IN_PREFIX = "Kyllene: check-in"
}

package dev.hermeskotlin.android.notify

import android.content.Context
import androidx.core.app.NotificationChannelCompat
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import dev.hermeskotlin.android.R
import dev.hermeskotlin.core.chat.ChatHost
import dev.hermeskotlin.core.chat.ChatSession
import dev.hermeskotlin.core.chat.ScreenUseKind
import dev.hermeskotlin.core.chat.ScreenUseTracker
import dev.hermeskotlin.core.notify3.Notify3Kind
import dev.hermeskotlin.core.settings.SettingsStore
import dev.hermeskotlin.core.settings.screenUseTold
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

/**
 * The open chat's bot starting to use its browser or the computer's screen while Kyllene is out of sight: a phone
 * notification through [Notify3Gate] under its own category ([Notify3Kind.ScreenUse], off until turned on in
 * Settings › Chat), so quiet hours and the daily cap apply. In sight, the chat's own capsule says it instead. It reads
 * only the chat the app already follows; nothing more is polled.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class ScreenUseNotifier(
    private val context: Context,
    private val host: ChatHost,
    private val settings: SettingsStore,
    private val visibility: AppVisibility,
    private val gate: Notify3Gate,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val tracker = ScreenUseTracker()

    fun start() {
        NotificationManagerCompat.from(context).createNotificationChannel(
            NotificationChannelCompat.Builder(CHANNEL, NotificationManagerCompat.IMPORTANCE_DEFAULT)
                .setName(context.getString(R.string.screenuse_channel)).build(),
        )
        scope.launch {
            host.session.flatMapLatest { chat: ChatSession? -> chat?.state?.map { chat to it } ?: flowOf(null) }.collect { pair ->
                val (chat, state) = pair ?: return@collect
                val notice = tracker.next(state, chat.profile, System.currentTimeMillis()) ?: return@collect
                val prefs = settings.settings.value ?: return@collect
                if (visibility.visible.value || !prefs.screenUseTold(notice.bot)) return@collect
                val name = notice.bot ?: context.getString(R.string.screenuse_your_bot_android)
                val text = context.getString(if (notice.kind == ScreenUseKind.Browser) R.string.screenuse_notif_browser else R.string.screenuse_notif_screen, name)
                val notification = NotificationCompat.Builder(context, CHANNEL)
                    .setSmallIcon(R.drawable.ic_notification)
                    .setColor(ContextCompat.getColor(context, R.color.notification_accent))
                    .setContentTitle(text)
                    .setSubText(state.title)
                    .setAutoCancel(true)
                    .setCategory(NotificationCompat.CATEGORY_STATUS)
                    .setContentIntent(openChat(context, state.storedSessionId, state.title))
                    .build()
                gate.post(Notify3Kind.ScreenUse, notice.chat, ID, notification)
            }
        }
    }

    private companion object {
        const val CHANNEL = "screen_use"
        const val ID = 320
    }
}

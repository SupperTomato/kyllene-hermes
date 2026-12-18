package dev.hermeskotlin.android.push4

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationChannelCompat
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import dev.hermeskotlin.android.LunaActivity
import dev.hermeskotlin.android.R
import dev.hermeskotlin.android.notify.AppVisibility
import dev.hermeskotlin.android.notify.ChatNotifications
import dev.hermeskotlin.android.notify.Notify3Gate
import dev.hermeskotlin.core.connection.ConnectionState
import dev.hermeskotlin.core.connection.GatewayConnection
import dev.hermeskotlin.core.notify3.Notify3Kind
import dev.hermeskotlin.core.phone.access.ConnectorBridge
import dev.hermeskotlin.core.push4.Push4ConnectorNotice
import dev.hermeskotlin.core.push4.Push4ConnectorStore
import dev.hermeskotlin.core.push4.Push4LogEntry
import dev.hermeskotlin.core.push4.Push4PushLog
import dev.hermeskotlin.core.push4.Push4RelayEnvelope
import dev.hermeskotlin.core.push4.Push4SeenEvents
import dev.hermeskotlin.core.push4.push4OpenNotice
import dev.hermeskotlin.core.push4.push4Proposals
import dev.hermeskotlin.core.settings.SettingsStore
import org.koin.core.context.GlobalContext

/**
 * What the official connector pushed through Luna's relay (R3-0-10, [159]): the relay's envelope, read off the same
 * ntfy topic or UnifiedPush endpoint Notifications anywhere uses ([dev.hermeskotlin.android.push.PushListener]). A
 * notice shows only once its sealed preview opens with the preview key this phone got at pairing; one the gateway
 * couldn't seal says only that something happened. Every one goes through [Notify3Gate]'s rules and the profile list
 * ([dev.hermeskotlin.core.push4.Push4Settings.allows]); in sight and connected, the app shows it already.
 */
class Push4ConnectorReceiver(
    private val context: Context,
    private val store: Push4ConnectorStore,
    private val settings: SettingsStore,
    private val gate: Notify3Gate,
    private val connection: GatewayConnection,
    private val visibility: AppVisibility,
    private val log: Push4PushLog,
) {
    private val seen = Push4SeenEvents { System.currentTimeMillis() / 1000 }

    /** Whether [text] is the relay's envelope: handled here (shown or dropped). False leaves it to herald-push's path. */
    suspend fun handle(text: String): Boolean {
        val envelope = Push4RelayEnvelope.parse(text) ?: return false
        val prefs = settings.settings.value ?: return true
        if (!prefs.push4.connectorPush) return true
        // Only an install this phone paired: anything else posted to the topic is dropped.
        val (gateway, keys) = store.byInstallId(envelope.installId) ?: return true
        when (envelope.type) {
            // The connector queued a phone tool call: fetch it now rather than at the next look.
            Push4RelayEnvelope.WAKE -> runCatching { GlobalContext.get().getOrNull<ConnectorBridge>()?.wake() }
            // Live Activity snapshots: Luna shows working bots in the app; nothing to tell here.
            Push4RelayEnvelope.ACTIVITY -> Unit
            Push4RelayEnvelope.NOTIFY -> {
                val body = envelope.body ?: return true
                val notice = push4OpenNotice(body, keys.installId, keys.previewKey, System.currentTimeMillis() / 1000) ?: return true
                if (!seen.firstTime(notice.eventId)) return true
                if (!prefs.push4.allows(gateway, notice.profile)) return true
                if (prefs.push4.pushLog && notice.sealed) {
                    log.add(
                        Push4LogEntry(
                            id = notice.eventId ?: "c-${System.nanoTime()}",
                            at = notice.issuedAt ?: (System.currentTimeMillis() / 1000),
                            gateway = gateway,
                            source = "connector",
                            kind = notice.kind,
                            bot = notice.profile,
                            title = listOfNotNull(notice.title, notice.subtitle).joinToString(" · "),
                            text = notice.body.orEmpty(),
                            session = notice.sessionId,
                        ),
                    )
                }
                // In sight and connected, the app has it already (an approval's card, a reply in its chat).
                if (visibility.visible.value && connection.state.value is ConnectionState.Connected) return true
                show(gateway, notice, prefs.push4.proposalButtons)
            }
        }
        return true
    }

    private fun show(gateway: String, notice: Push4ConnectorNotice, proposals: Boolean) {
        val kind = when {
            notice.asks -> Notify3Kind.Request
            notice.kind == "reply" -> Notify3Kind.Reply
            notice.kind == "delivery" -> Notify3Kind.Automation
            else -> Notify3Kind.System
        }
        val channel = if (notice.asks) CHANNEL_ASKS else CHANNEL_NEWS
        val title = when {
            !notice.sealed -> context.getString(R.string.push4_connector_title)
            notice.asks -> notice.title ?: context.getString(R.string.push4_connector_asks)
            else -> notice.title ?: context.getString(R.string.push4_connector_title)
        }
        val text = if (notice.sealed) notice.body ?: context.getString(R.string.push4_connector_open) else context.getString(R.string.push4_connector_content_free)
        val tag = "push4:" + (notice.requestId ?: notice.sessionId ?: notice.eventId ?: "news")
        val builder = NotificationCompat.Builder(context, channel)
            .setSmallIcon(R.drawable.ic_notification)
            .setColor(ContextCompat.getColor(context, R.color.notification_accent))
            .setContentTitle(title)
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setSubText(notice.profile?.let { "@$it" })
            .setContentIntent(openChat(notice.sessionId, notice.profile, tag))
            .setAutoCancel(true)
            .setCategory(if (notice.asks) NotificationCompat.CATEGORY_REMINDER else NotificationCompat.CATEGORY_MESSAGE)
            .setPriority(if (notice.asks) NotificationCompat.PRIORITY_HIGH else NotificationCompat.PRIORITY_DEFAULT)
        val session = notice.sessionId
        if (proposals && notice.sealed && session != null) {
            push4Proposals(notice.body.orEmpty()).firstOrNull()?.let { number ->
                Push4Actions.addProposalButtons(context, builder, gateway, notice.profile, session, number, tag, ID)
            }
        }
        gate.post(kind, tag, ID, builder.build())
    }

    private fun openChat(session: String?, profile: String?, tag: String): PendingIntent {
        val intent = Intent(context, LunaActivity::class.java).setAction(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
            .setFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED)
        if (session != null) {
            intent.putExtra(ChatNotifications.EXTRA_OPEN_SESSION, session)
            profile?.let { intent.putExtra(ChatNotifications.EXTRA_OPEN_PROFILE, it) }
            intent.addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        }
        return PendingIntent.getActivity(context, tag.hashCode(), intent, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
    }

    companion object {
        const val CHANNEL_NEWS = "push4_connector"
        const val CHANNEL_ASKS = "push4_connector_asks"

        /** This area's notification id, apart from ChatNotifications' and Notify3Gate's. */
        const val ID = 401

        fun createChannels(context: Context) {
            NotificationManagerCompat.from(context).createNotificationChannelsCompat(
                listOf(
                    NotificationChannelCompat.Builder(CHANNEL_NEWS, NotificationManagerCompat.IMPORTANCE_DEFAULT)
                        .setName(context.getString(R.string.push4_channel_news)).build(),
                    NotificationChannelCompat.Builder(CHANNEL_ASKS, NotificationManagerCompat.IMPORTANCE_HIGH)
                        .setName(context.getString(R.string.push4_channel_asks)).build(),
                ),
            )
        }
    }
}

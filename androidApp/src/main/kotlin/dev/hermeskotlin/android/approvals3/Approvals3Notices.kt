package dev.hermeskotlin.android.approvals3

import android.annotation.SuppressLint
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.media.AudioAttributes
import android.net.Uri
import android.os.Handler
import android.os.Looper
import androidx.core.app.NotificationChannelCompat
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.app.RemoteInput
import androidx.core.content.ContextCompat
import androidx.core.os.HandlerCompat
import dev.hermeskotlin.android.R
import dev.hermeskotlin.android.notify.AppVisibility
import dev.hermeskotlin.android.notify.ChatNotifications
import dev.hermeskotlin.android.notify.NotificationActionReceiver
import dev.hermeskotlin.android.notify.Notify3Gate
import dev.hermeskotlin.core.approvals3.AgentCallDeclineNote
import dev.hermeskotlin.core.approvals3.AgentCallLogEntry
import dev.hermeskotlin.core.approvals3.AgentCallLogOutcome
import dev.hermeskotlin.core.approvals3.AgentCallMissed
import dev.hermeskotlin.core.approvals3.AgentCallRingtones
import dev.hermeskotlin.core.approvals3.AgentCallsLog
import dev.hermeskotlin.core.approvals3.Approvals3DangerZh
import dev.hermeskotlin.core.approvals3.Approvals3Deadline
import dev.hermeskotlin.core.approvals3.Approvals3DeadlineClock
import dev.hermeskotlin.core.approvals3.Approvals3Requests
import dev.hermeskotlin.core.approvals3.Approvals3TimeoutsSource
import dev.hermeskotlin.core.chat.ApprovalChoice
import dev.hermeskotlin.core.chat.InputRequest
import dev.hermeskotlin.core.chat.choicesAway
import dev.hermeskotlin.core.notify3.Notify3Kind
import dev.hermeskotlin.core.phone.CallOutcome
import dev.hermeskotlin.core.phone.CallReason
import dev.hermeskotlin.core.settings.Approvals3Confirm
import dev.hermeskotlin.core.settings.SettingsStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import dev.hermeskotlin.core.chat.ChatHost
import dev.hermeskotlin.core.chat.SessionWatcher
import org.koin.mp.KoinPlatform
import kotlinx.coroutines.launch

/**
 * This area's notifications and the call extras [ChatNotifications] asks for ([ChatNotifications.approvals3]):
 * - an approval's notice gets Allow once, Deny, Deny with a note and Snooze (Allow for this chat after them, shown on
 *   a watch); with Confirm Allow on, its Allows open the fingerprint check first;
 * - one reminder two minutes before an unanswered approval is denied by itself, through the round-3 rules;
 * - a call from the agent rings with its bot's ringtone, offers Decline with a note, and answers itself after the
 *   chosen delay; one that rings out leaves a "Missed call" notice with Call back, through the round-3 rules;
 * - every call the agent placed goes in the recent calls list.
 */
class Approvals3Notices(
    private val context: Context,
    private val settings: SettingsStore,
    private val notifications: ChatNotifications,
    private val gate: Notify3Gate,
    private val visibility: AppVisibility,
    private val requests: Approvals3Requests,
    private val clock: Approvals3DeadlineClock,
    private val timeouts: Approvals3TimeoutsSource,
    private val calls: AgentCallsLog,
) {
    private val manager = NotificationManagerCompat.from(context)
    private val main = Handler(Looper.getMainLooper())
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val reminders = mutableMapOf<String, Job>()
    private val channels = mutableSetOf<String>()

    private fun str(id: Int, vararg args: Any): String = context.getString(id, *args)

    fun start() {
        manager.createNotificationChannelsCompat(
            listOf(
                NotificationChannelCompat.Builder(CHANNEL_REMINDER, NotificationManagerCompat.IMPORTANCE_HIGH)
                    .setName(str(R.string.approvals3_channel_reminder)).build(),
                NotificationChannelCompat.Builder(CHANNEL_MISSED, NotificationManagerCompat.IMPORTANCE_DEFAULT)
                    .setName(str(R.string.approvals3_channel_missed)).build(),
            ),
        )
        watchReminders()
    }

    // ── The approval's notice ─────────────────────────────────────────────────────────────────────────────

    /** Adds an approval's buttons to [builder]; [chat] is the chat it waits in. Always true: these replace the old ones. */
    fun approvalActions(builder: NotificationCompat.Builder, request: InputRequest.Approval, chat: String?): Boolean {
        translate(builder, request)
        val choices = request.choicesAway
        addAllow(builder, request, ApprovalChoice.Once)
        builder.addAction(NotificationCompat.Action.Builder(0, str(R.string.approvals3_n_deny), approve(request.id, ApprovalChoice.Deny)).setAuthenticationRequired(true).build())
        builder.addAction(denyWithNote(request.id, chat))
        builder.addAction(NotificationCompat.Action.Builder(0, str(R.string.approvals3_n_snooze), snooze(request.id, chat)).build())
        // A phone shows three buttons; a watch shows them all.
        if (ApprovalChoice.Session in choices) addAllow(builder, request, ApprovalChoice.Session)
        return true
    }

    private fun addAllow(builder: NotificationCompat.Builder, request: InputRequest.Approval, choice: ApprovalChoice) {
        val label = str(if (choice == ApprovalChoice.Once) R.string.approvals3_n_allow_once else R.string.approvals3_n_allow_session)
        val confirm = settings.settings.value?.approvals3Phone?.confirmAllow ?: Approvals3Confirm.Off
        val intent = if (confirm == Approvals3Confirm.Off) approve(request.id, choice) else Approvals3ConfirmActivity.intent(context, request.id, choice)
        builder.addAction(NotificationCompat.Action.Builder(0, label, intent).setAuthenticationRequired(true).build())
    }

    /** The gateway's English reason in Chinese, with the app in Chinese (Settings › Approvals and calls). */
    private fun translate(builder: NotificationCompat.Builder, request: InputRequest.Approval) {
        val chinese = str(R.string.approvals3_reason_language) == "zh"
        if (!chinese || settings.settings.value?.approvals3?.translateReasons == false || request.description.isBlank()) return
        val reason = Approvals3DangerZh.translate(request.description)
        val body = listOf(reason, request.command).filter { it.isNotBlank() }.joinToString("\n\n")
        builder.setStyle(NotificationCompat.BigTextStyle().bigText(body))
        if (request.command.isBlank()) builder.setContentText(reason)
    }

    private fun approve(requestId: String, choice: ApprovalChoice): PendingIntent = broadcast(
        NotificationActionReceiver.ACTION_APPROVE, "approvals3:$requestId:${choice.wire}",
    ) {
        putExtra(NotificationActionReceiver.EXTRA_REQUEST_ID, requestId)
        putExtra(NotificationActionReceiver.EXTRA_CHOICE, choice.wire)
    }

    private fun denyWithNote(requestId: String, chat: String?): NotificationCompat.Action {
        val input = RemoteInput.Builder(NotificationActionReceiver.KEY_TEXT).setLabel(str(R.string.approvals3_n_note_label)).build()
        val intent = broadcast(Approvals3Actions.ACTION_DENY_NOTE, requestId, mutable = true) {
            putExtra(NotificationActionReceiver.EXTRA_REQUEST_ID, requestId)
            chat?.let { putExtra(NotificationActionReceiver.EXTRA_SESSION_ID, it) }
        }
        return NotificationCompat.Action.Builder(0, str(R.string.approvals3_n_deny_note), intent)
            .addRemoteInput(input).setAllowGeneratedReplies(false).setAuthenticationRequired(true).build()
    }

    private fun snooze(requestId: String, chat: String?): PendingIntent = broadcast(Approvals3Actions.ACTION_SNOOZE, requestId) {
        putExtra(NotificationActionReceiver.EXTRA_REQUEST_ID, requestId)
        chat?.let { putExtra(NotificationActionReceiver.EXTRA_SESSION_ID, it) }
    }

    /**
     * Snoozed: the notice goes, and comes back after [SNOOZE_MS], or a minute before Hermes would deny it by itself
     * when that's sooner; nothing comes back for one answered meanwhile.
     */
    fun snoozed(requestId: String) {
        notifications.cancelRequest(requestId)
        manager.cancel(requestId, REMINDER_ID)
        val item = requests.find(requestId) ?: return
        val now = System.currentTimeMillis()
        val deadline = clock.deadline(item.request)
        val back = listOfNotNull(SNOOZE_MS, deadline?.let { it - SNOOZE_LEAD_MS - now }).min().coerceAtLeast(SNOOZE_MIN_MS)
        scope.launch {
            delay(back)
            val still = requests.find(requestId) ?: return@launch
            notifications.postRequest(still.chatId, still.title, still.request, profile = still.profile)
        }
    }

    // ── The reminder before the deadline ──────────────────────────────────────────────────────────────────

    /** Keeps one reminder timer per waiting approval while the setting is on; an answered one's is cancelled. */
    @OptIn(ExperimentalCoroutinesApi::class)
    private fun watchReminders() {
        val koin = KoinPlatform.getKoinOrNull() ?: return
        val host = koin.getOrNull<ChatHost>() ?: return
        val watcher = koin.getOrNull<SessionWatcher>()
        val openRequests = host.session.flatMapLatest { it?.state ?: flowOf(null) }.map { it?.inputRequests?.map { r -> r.id } }.distinctUntilChanged()
        val watched = watcher?.chats?.map { chats -> chats.values.flatMap { c -> c.requests.map { it.id } } } ?: flowOf(emptyList())
        scope.launch {
            combine(openRequests, watched, settings.settings, clock.timeouts) { _, _, _, _ -> Unit }.collect { refresh() }
        }
    }

    private fun refresh() {
        val on = settings.settings.value?.approvals3?.reminder != false
        val waiting = if (on) requests.waiting().filter { it.request is InputRequest.Approval } else emptyList()
        val ids = waiting.mapTo(HashSet()) { it.request.id }
        reminders.keys.filter { it !in ids }.forEach { id ->
            reminders.remove(id)?.cancel()
            manager.cancel(id, REMINDER_ID)
        }
        if (waiting.isNotEmpty()) scope.launch { timeouts.ensure() }
        for (item in waiting) {
            if (item.request.id in reminders) continue
            val at = Approvals3Deadline.reminderAt(clock.deadline(item.request), System.currentTimeMillis()) ?: continue
            reminders[item.request.id] = scope.launch {
                delay(at - System.currentTimeMillis())
                val still = requests.find(item.request.id) ?: return@launch
                // In sight, the card itself says it; the reminder is for a phone in a pocket.
                if (!visibility.visible.value) postReminder(still.request as InputRequest.Approval, still.chatId, still.title)
            }
        }
    }

    @SuppressLint("MissingPermission") // The gate checks it.
    private fun postReminder(request: InputRequest.Approval, chat: String?, title: String) {
        val builder = NotificationCompat.Builder(context, CHANNEL_REMINDER)
            .setSmallIcon(R.drawable.ic_notification)
            .setColor(ContextCompat.getColor(context, R.color.notification_accent))
            .setContentTitle(str(R.string.approvals3_n_reminder_title))
            .setContentText(str(R.string.approvals3_n_reminder_text, title.ifBlank { str(R.string.app_name) }))
            .setStyle(NotificationCompat.BigTextStyle().bigText(listOf(str(R.string.approvals3_n_reminder_text, title.ifBlank { str(R.string.app_name) }), request.command).filter { it.isNotBlank() }.joinToString("\n\n")))
            .setCategory(NotificationCompat.CATEGORY_REMINDER)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setContentIntent(openApp(chat, title))
            .setAutoCancel(true)
            .setTimeoutAfter(Approvals3Deadline.REMINDER_BEFORE_MS)
        addAllow(builder, request, ApprovalChoice.Once)
        builder.addAction(NotificationCompat.Action.Builder(0, str(R.string.approvals3_n_deny), approve(request.id, ApprovalChoice.Deny)).setAuthenticationRequired(true).build())
        builder.addAction(NotificationCompat.Action.Builder(0, str(R.string.approvals3_n_snooze), snooze(request.id, chat)).build())
        gate.post(Notify3Kind.Request, request.id, REMINDER_ID, builder.build())
    }

    // ── Calls from the agent ──────────────────────────────────────────────────────────────────────────────

    /** The channel a call rings in: one per ringtone, for its bot's own or the one for all calls; null for the usual. */
    fun callChannel(call: ChatNotifications.Ringing): String? {
        val phone = settings.settings.value?.approvals3Phone ?: return null
        val tone = AgentCallRingtones.toneFor(call.scope?.profile, phone.botRingtones, phone.callRingtone) ?: return null
        val id = AgentCallRingtones.channelId(tone) ?: return null
        if (channels.add(id)) {
            manager.createNotificationChannel(
                NotificationChannelCompat.Builder(id, NotificationManagerCompat.IMPORTANCE_HIGH)
                    .setName(str(R.string.approvals3_channel_calls_tone))
                    .setSound(
                        Uri.parse(tone),
                        AudioAttributes.Builder()
                            .setUsage(AudioAttributes.USAGE_NOTIFICATION_RINGTONE)
                            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                            .build(),
                    )
                    .setVibrationEnabled(true)
                    .setVibrationPattern(longArrayOf(0, 800, 600, 800, 600, 800, 1_600))
                    .build(),
            )
        }
        return id
    }

    /** Decline with a note on a ringing call's notification: the quick notes as one-tap answers, or a typed one. */
    fun callExtras(builder: NotificationCompat.Builder, call: ChatNotifications.Ringing) {
        val notes = AgentCallDeclineNote.QUICK.keys.map {
            str(
                when (it) {
                    "busy" -> R.string.approvals3_n_busy
                    "outside" -> R.string.approvals3_n_outside
                    else -> R.string.approvals3_n_text
                },
            )
        }
        val input = RemoteInput.Builder(NotificationActionReceiver.KEY_TEXT)
            .setLabel(str(R.string.approvals3_n_note_label))
            .setChoices(notes.toTypedArray())
            .build()
        val intent = broadcast(Approvals3Actions.ACTION_CALL_NOTE, call.id, mutable = true) {
            putExtra(NotificationActionReceiver.EXTRA_REQUEST_ID, call.id)
        }
        builder.addAction(
            NotificationCompat.Action.Builder(0, str(R.string.approvals3_n_decline_note), intent)
                .addRemoteInput(input).setAllowGeneratedReplies(false).setAuthenticationRequired(true).build(),
        )
    }

    /** A call from the agent just started ringing: answered by itself after the chosen delay, if still ringing then. */
    fun rang(call: ChatNotifications.Ringing) {
        if (call.agent == null) return
        val seconds = settings.settings.value?.approvals3Phone?.autoAnswerSeconds ?: 0
        if (seconds <= 0) return
        HandlerCompat.postDelayed(main, {
            if (call.id !in notifications.ringing.value) return@postDelayed
            val open = notifications.answer(call.id) ?: return@postDelayed
            runCatching { context.startActivity(open) }
        }, "approvals3:auto:${call.id}", seconds * 1_000L)
    }

    /**
     * How a call the agent placed ended: kept in the recent calls, and one that rang out (or came in quiet hours) leaves
     * a "Missed call · <bot>: <reason>" notice with Call back, through the round-3 rules.
     */
    fun agentCallEnded(storedSessionId: String?, title: String?, reason: CallReason, profile: String?, gateway: String?, outcome: CallOutcome, note: String?) {
        val caller = title?.takeIf { it.isNotBlank() } ?: "Hermes"
        val logged = when (outcome) {
            CallOutcome.Answered -> AgentCallLogOutcome.Answered
            CallOutcome.Declined -> AgentCallLogOutcome.Declined
            CallOutcome.NoAnswer -> AgentCallLogOutcome.Missed
            CallOutcome.Busy -> AgentCallLogOutcome.Busy
            CallOutcome.Quiet -> AgentCallLogOutcome.Quiet
        }
        val entry = AgentCallLogEntry(
            id = "call-" + System.currentTimeMillis() + "-" + (storedSessionId ?: ""),
            at = System.currentTimeMillis(),
            caller = caller,
            reason = reason.reason,
            outcome = logged,
            chatId = storedSessionId,
            gateway = gateway,
            profile = profile,
            note = note,
        )
        scope.launch {
            calls.record(entry)
            val missed = outcome == CallOutcome.NoAnswer || outcome == CallOutcome.Quiet
            if (missed && settings.settings.value?.approvals3Phone?.missedCallNotices != false) postMissed(entry)
        }
    }

    @SuppressLint("MissingPermission") // The gate checks it.
    private fun postMissed(entry: AgentCallLogEntry) {
        val line = str(R.string.approvals3_n_missed_text, entry.caller, AgentCallMissed.preview(entry.reason))
        val builder = NotificationCompat.Builder(context, CHANNEL_MISSED)
            .setSmallIcon(R.drawable.ic_notification)
            .setColor(ContextCompat.getColor(context, R.color.notification_accent))
            .setContentTitle(str(R.string.approvals3_n_missed_title))
            .setContentText(line)
            .setStyle(NotificationCompat.BigTextStyle().bigText(str(R.string.approvals3_n_missed_text, entry.caller, entry.reason)))
            .setCategory(NotificationCompat.CATEGORY_MISSED_CALL)
            .setContentIntent(openApp(entry.chatId, entry.caller))
            .setAutoCancel(true)
        if (entry.chatId != null) {
            builder.addAction(
                NotificationCompat.Action.Builder(0, str(R.string.approvals3_n_call_back), broadcast(Approvals3Actions.ACTION_CALL_BACK, entry.id) {
                    putExtra(Approvals3Actions.EXTRA_CALL, entry.id)
                }).build(),
            )
        }
        gate.post(Notify3Kind.Other, entry.id, MISSED_ID, builder.build())
    }

    fun cancelMissed(entryId: String) = manager.cancel(entryId, MISSED_ID)

    // ── Shared ────────────────────────────────────────────────────────────────────────────────────────────

    private fun openApp(chat: String?, title: String?): PendingIntent {
        val intent = (context.packageManager.getLaunchIntentForPackage(context.packageName) ?: Intent())
            .setFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED)
        if (chat != null) {
            intent.putExtra(ChatNotifications.EXTRA_OPEN_SESSION, chat).putExtra(ChatNotifications.EXTRA_OPEN_TITLE, title)
            intent.addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        }
        return PendingIntent.getActivity(context, ("approvals3:open:" + chat).hashCode(), intent, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
    }

    private fun broadcast(action: String, key: String, mutable: Boolean = false, extras: Intent.() -> Unit = {}): PendingIntent {
        val intent = Intent(context, NotificationActionReceiver::class.java).setAction(action).apply(extras)
        val flags = PendingIntent.FLAG_UPDATE_CURRENT or if (mutable) PendingIntent.FLAG_MUTABLE else PendingIntent.FLAG_IMMUTABLE
        return PendingIntent.getBroadcast(context, (action + key).hashCode(), intent, flags)
    }

    companion object {
        const val CHANNEL_REMINDER = "approvals3_reminder"
        const val CHANNEL_MISSED = "approvals3_missed"

        /** This area's notification ids, apart from ChatNotifications' (1 to 11, 73) and Notify3Gate's (301 to 306). */
        const val REMINDER_ID = 331
        const val MISSED_ID = 332

        const val SNOOZE_MS = 10 * 60_000L
        private const val SNOOZE_LEAD_MS = 60_000L
        private const val SNOOZE_MIN_MS = 15_000L
    }
}

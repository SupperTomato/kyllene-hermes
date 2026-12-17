package dev.hermeskotlin.android.approvals3

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Bundle
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.lifecycleScope
import dev.hermeskotlin.android.R
import dev.hermeskotlin.android.notify.ChatNotifications
import dev.hermeskotlin.android.notify.NotificationActionReceiver
import dev.hermeskotlin.android.notify.RequestAnswers
import dev.hermeskotlin.core.approvals3.AgentCallDeclineNote
import dev.hermeskotlin.core.approvals3.AgentCallsLog
import dev.hermeskotlin.core.approvals3.Approvals3Requests
import dev.hermeskotlin.core.chat.ApprovalChoice
import dev.hermeskotlin.core.chat.InputAnswers
import dev.hermeskotlin.core.chat.InputRequest
import dev.hermeskotlin.core.settings.Approvals3Confirm
import dev.hermeskotlin.core.settings.SettingsStore
import dev.hermeskotlin.ui.approvals3.Approvals3CallBack
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.koin.android.ext.android.inject

/**
 * What this area's notification buttons do, from [NotificationActionReceiver]: deny an approval with a note (the note
 * goes to the chat once the run settles), snooze an approval, decline a ringing call with a note, call back a missed
 * call. Also declining a call with a note from the full-screen ring.
 */
class Approvals3Actions(
    private val context: Context,
    private val notifications: ChatNotifications,
    private val answers: RequestAnswers,
    private val requests: Approvals3Requests,
    private val notices: Approvals3Notices,
    private val calls: AgentCallsLog,
    private val scope: CoroutineScope,
) {
    suspend fun handle(intent: Intent, text: String?) {
        when (intent.action) {
            ACTION_DENY_NOTE -> {
                val id = intent.getStringExtra(NotificationActionReceiver.EXTRA_REQUEST_ID) ?: return
                val note = text?.trim()?.takeIf { it.isNotEmpty() } ?: return
                val chat = intent.getStringExtra(NotificationActionReceiver.EXTRA_SESSION_ID) ?: requests.find(id)?.chatId
                denyWithNote(id, chat, note)
            }
            ACTION_SNOOZE -> {
                val id = intent.getStringExtra(NotificationActionReceiver.EXTRA_REQUEST_ID) ?: return
                withContext(Dispatchers.Main) { notices.snoozed(id) }
            }
            ACTION_CALL_NOTE -> {
                val id = intent.getStringExtra(NotificationActionReceiver.EXTRA_REQUEST_ID) ?: return
                val note = text?.let(AgentCallDeclineNote::check) ?: return
                declineCall(id, note)
            }
            ACTION_CALL_BACK -> {
                val entryId = intent.getStringExtra(EXTRA_CALL) ?: return
                calls.load()
                val entry = calls.entries.value.firstOrNull { it.id == entryId } ?: return
                withContext(Dispatchers.Main) {
                    notices.cancelMissed(entryId)
                    org.koin.mp.KoinPlatform.getKoinOrNull()?.getOrNull<Approvals3CallBack>()?.callBack(entry)
                }
            }
        }
    }

    /** Denies approval [id], then gives [chat] the user's [note] as their next words, queued behind the run. */
    private suspend fun denyWithNote(id: String, chat: String?, note: String) {
        val outcome = answers.answer(id) { InputAnswers.approval(ApprovalChoice.Deny) }
        if (outcome != RequestAnswers.Outcome.Answered) {
            if (outcome == RequestAnswers.Outcome.NotConnected) {
                notifications.postFailure(id, ChatNotifications.REQUEST_ID, R.string.notification_answer_not_connected)
            }
            return
        }
        if (chat == null || !requests.sendAfter(chat, note)) {
            notifications.postFailure(id, ChatNotifications.REQUEST_ID, R.string.approvals3_n_note_not_sent)
        }
    }

    /**
     * Declines the call ringing as [id] with [note]: a call the agent placed hears it with the outcome; an approval's
     * call denies it and tells the chat why, a question's answers it with the note.
     */
    fun declineCall(id: String, note: String) {
        scope.launch {
            val call = withContext(Dispatchers.Main) { notifications.ringing.value[id] } ?: return@launch
            val agent = call.agent
            if (agent != null) {
                agent.declineNote = note
                withContext(Dispatchers.Main) { notifications.decline(id) }
                return@launch
            }
            val request = call.request ?: return@launch
            withContext(Dispatchers.Main) { notifications.decline(id) }
            when (request) {
                is InputRequest.Approval -> {
                    val denied = answers.answer(id) { InputAnswers.approval(ApprovalChoice.Deny) }
                    if (denied == RequestAnswers.Outcome.Answered) call.storedSessionId?.let { requests.sendAfter(it, AgentCallDeclineNote.forChat(note)) }
                }
                is InputRequest.Clarify -> answers.answer(id) { InputAnswers.clarify(request, listOf(listOf(note))) }
                else -> Unit
            }
        }
    }

    companion object {
        const val ACTION_DENY_NOTE = "dev.hermeskotlin.action.APPROVALS3_DENY_NOTE"
        const val ACTION_SNOOZE = "dev.hermeskotlin.action.APPROVALS3_SNOOZE"
        const val ACTION_CALL_NOTE = "dev.hermeskotlin.action.APPROVALS3_CALL_NOTE"
        const val ACTION_CALL_BACK = "dev.hermeskotlin.action.APPROVALS3_CALL_BACK"
        const val EXTRA_CALL = "approvals3_call"
        val ACTIONS = setOf(ACTION_DENY_NOTE, ACTION_SNOOZE, ACTION_CALL_NOTE, ACTION_CALL_BACK)
    }
}

/**
 * An Allow from a notification with Settings › Approvals and calls › Confirm Allow on: the fingerprint, face or screen
 * lock first, over whatever is on screen, then the answer as the notification's own button would send it. Cancelled,
 * nothing is sent and the notification stays.
 */
class Approvals3ConfirmActivity : FragmentActivity() {
    private val answers: RequestAnswers by inject()
    private val settings: SettingsStore by inject()
    private val notifications: ChatNotifications by inject()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val id = intent.getStringExtra(NotificationActionReceiver.EXTRA_REQUEST_ID)
        val choice = intent.getStringExtra(NotificationActionReceiver.EXTRA_CHOICE)?.let(ApprovalChoice::fromWire)
        if (id == null || choice == null || savedInstanceState != null) return finish()
        lifecycleScope.launch {
            val mode = settings.settings.value?.approvals3Phone?.confirmAllow ?: Approvals3Confirm.Off
            // The notification's chat isn't known here: "first in each chat" asks every time from a notification.
            val ok = mode == Approvals3Confirm.Off || approvals3Authenticate(
                this@Approvals3ConfirmActivity,
                getString(R.string.approvals3_n_confirm_title),
                getString(R.string.approvals3_n_confirm_detail),
            )
            if (ok) {
                val outcome = answers.answer(id) { InputAnswers.approval(choice) }
                if (outcome == RequestAnswers.Outcome.NotConnected) {
                    notifications.postFailure(id, ChatNotifications.REQUEST_ID, R.string.notification_answer_not_connected)
                }
            }
            finish()
        }
    }

    companion object {
        fun intent(context: Context, requestId: String, choice: ApprovalChoice): PendingIntent {
            val intent = Intent(context, Approvals3ConfirmActivity::class.java)
                .putExtra(NotificationActionReceiver.EXTRA_REQUEST_ID, requestId)
                .putExtra(NotificationActionReceiver.EXTRA_CHOICE, choice.wire)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_NO_HISTORY or Intent.FLAG_ACTIVITY_EXCLUDE_FROM_RECENTS)
            return PendingIntent.getActivity(
                context,
                ("approvals3:confirm:$requestId:${choice.wire}").hashCode(),
                intent,
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
            )
        }
    }
}

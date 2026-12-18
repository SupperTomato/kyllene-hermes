package dev.hermeskotlin.android.push4

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import dev.hermeskotlin.android.R
import dev.hermeskotlin.core.bots.BotsApi
import dev.hermeskotlin.core.connection.ConnectionState
import dev.hermeskotlin.core.connection.GatewayConnection
import dev.hermeskotlin.core.push4.push4ProposalCommand
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import org.koin.core.component.KoinComponent
import org.koin.core.component.inject

/**
 * Buttons on push4's notifications ([158] proposals, [178] answers off-network). Each asks for the phone to be
 * unlocked first, as approvals do: from a locked phone, Approve would act for whoever holds it.
 */
object Push4Actions {
    const val ACTION_PROPOSAL = "io.github.suppertomato.luna.push4.PROPOSAL"
    const val ACTION_OFFLINE_ANSWER = "io.github.suppertomato.luna.push4.OFFLINE_ANSWER"
    const val EXTRA_GATEWAY = "push4_gateway"
    const val EXTRA_PROFILE = "push4_profile"
    const val EXTRA_SESSION = "push4_session"
    const val EXTRA_NUMBER = "push4_number"
    const val EXTRA_APPROVE = "push4_approve"
    const val EXTRA_TAG = "push4_tag"
    const val EXTRA_ID = "push4_id"
    const val EXTRA_REQUEST = "push4_request"
    const val EXTRA_CHOICE = "push4_choice"

    /** Approve and Deny for proposal [number] of [session]: `/proposal yes|no N` into that chat. */
    fun addProposalButtons(
        context: Context,
        builder: NotificationCompat.Builder,
        gateway: String,
        profile: String?,
        session: String,
        number: Int,
        tag: String,
        id: Int,
    ) {
        fun intent(approve: Boolean): PendingIntent {
            val intent = Intent(context, Push4ActionReceiver::class.java).setAction(ACTION_PROPOSAL)
                .putExtra(EXTRA_GATEWAY, gateway).putExtra(EXTRA_PROFILE, profile).putExtra(EXTRA_SESSION, session)
                .putExtra(EXTRA_NUMBER, number).putExtra(EXTRA_APPROVE, approve).putExtra(EXTRA_TAG, tag).putExtra(EXTRA_ID, id)
            return PendingIntent.getBroadcast(context, "$tag/$number/$approve".hashCode(), intent, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        }
        builder.addAction(
            NotificationCompat.Action.Builder(0, context.getString(R.string.push4_proposal_approve, number), intent(true))
                .setAuthenticationRequired(true).build(),
        )
        builder.addAction(
            NotificationCompat.Action.Builder(0, context.getString(R.string.push4_proposal_deny), intent(false))
                .setAuthenticationRequired(true).build(),
        )
    }
}

/** Runs a push4 notification's button, off the app's screen. */
class Push4ActionReceiver : BroadcastReceiver(), KoinComponent {
    private val connection: GatewayConnection by inject()

    override fun onReceive(context: Context, intent: Intent) {
        val pending = goAsync()
        scope.launch {
            try {
                when (intent.action) {
                    Push4Actions.ACTION_PROPOSAL -> proposal(context, intent)
                    Push4Actions.ACTION_OFFLINE_ANSWER -> Push4OfflineAnswers.answerFrom(context, intent)
                }
            } catch (e: Exception) {
                Log.w(TAG, "push4 action failed: ${e::class.simpleName}")
            } finally {
                pending.finish()
            }
        }
    }

    private suspend fun proposal(context: Context, intent: Intent) {
        val gateway = intent.getStringExtra(Push4Actions.EXTRA_GATEWAY) ?: return
        val session = intent.getStringExtra(Push4Actions.EXTRA_SESSION) ?: return
        val number = intent.getIntExtra(Push4Actions.EXTRA_NUMBER, -1).takeIf { it >= 0 } ?: return
        val approve = intent.getBooleanExtra(Push4Actions.EXTRA_APPROVE, false)
        val tag = intent.getStringExtra(Push4Actions.EXTRA_TAG)
        val id = intent.getIntExtra(Push4Actions.EXTRA_ID, Push4ConnectorReceiver.ID)
        // Only over the gateway the proposal came from, once the connection is up (a few seconds at most).
        val connected = withTimeoutOrNull(CONNECT_WAIT_MS) {
            connection.state.first { it is ConnectionState.Connected && it.gateway.value == gateway }
        }
        val sent = connected != null && runCatching {
            BotsApi(connection).sendToChat(intent.getStringExtra(Push4Actions.EXTRA_PROFILE), session, push4ProposalCommand(number, approve))
        }.isSuccess
        val manager = NotificationManagerCompat.from(context)
        if (sent) {
            manager.cancel(tag, id)
        } else {
            Push4Notices.failed(context, tag, id, context.getString(R.string.push4_proposal_failed))
        }
    }

    private companion object {
        const val TAG = "Push4Actions"
        const val CONNECT_WAIT_MS = 15_000L
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    }
}

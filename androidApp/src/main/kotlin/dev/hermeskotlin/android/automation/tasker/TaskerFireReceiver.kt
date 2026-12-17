package dev.hermeskotlin.android.automation.tasker

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log

/**
 * Tasker fires Herald's action here (after l3ad3r1's Hermes-Agent-Android TaskerPluginReceiver). Exported for Tasker to
 * reach, and useless to any other app: a fire counts only with the token of a host the user approved ([TaskerHosts]),
 * and only while Settings › Phone › Tasker and automation apps is on (the component is disabled otherwise, and the
 * prompt service checks again). The prompt runs in [AutomationPromptService]; a host that waits for the reply is told
 * it's coming ([TaskerContract.RESULT_PENDING]) and gets it through its completion intent.
 */
class TaskerFireReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != TaskerContract.ACTION_FIRE) return
        val action = TaskerAction.from(intent.getBundleExtra(TaskerContract.EXTRA_BUNDLE))
        if (TaskerHosts(context).hostForToken(action.token) == null) {
            Log.w(TAG, "Dropped a Tasker action without an approved host's token")
            return
        }
        val completion = intent.getStringExtra(TaskerContract.EXTRA_COMPLETION_INTENT)
        if (isOrderedBroadcast && completion != null) resultCode = TaskerContract.RESULT_PENDING
        AutomationPromptService.run(context, action, completion)
    }

    private companion object {
        const val TAG = "TaskerAction"
    }
}

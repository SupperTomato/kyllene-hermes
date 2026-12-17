package dev.hermeskotlin.android.automation.tasker

import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.lifecycle.lifecycleScope
import dev.hermeskotlin.android.automation.automationAllows
import dev.hermeskotlin.core.settings.SettingsStore
import dev.hermeskotlin.ui.automation.TaskerActionForm
import dev.hermeskotlin.ui.automation.TaskerActionScreen
import kotlinx.coroutines.launch
import org.koin.android.ext.android.inject

/**
 * The settings of Herald's Tasker action (Locale's EDIT_SETTING, after l3ad3r1's Hermes-Agent-Android
 * TaskerPluginActivity): the prompt, where it goes, how long to wait and whether to read the reply aloud. Tasker starts it
 * for a result, so the app asking is known: saving approves it ([TaskerHosts]) and puts its token in the settings the
 * host keeps. Only while Settings › Phone › Tasker and automation apps is on (AutomationEntryPoints).
 */
class TaskerConfigActivity : ComponentActivity() {
    private val settings: SettingsStore by inject()

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        setResult(Activity.RESULT_CANCELED)
        lifecycleScope.launch { if (!automationAllows(settings) { it.automationTasker }) finish() }
        // Known only when started for a result, which every Locale host does.
        val host = callingActivity?.packageName ?: callingPackage
        val hosts = TaskerHosts(this)
        val saved = TaskerAction.from(intent.getBundleExtra(TaskerContract.EXTRA_BUNDLE))
        val initial = TaskerActionForm(saved.prompt, saved.profile, saved.chatId, saved.timeoutSeconds, saved.speak)
        setContent {
            TaskerActionScreen(
                host = host?.let(::labelOf),
                approved = host != null && hosts.isApproved(host),
                initial = initial,
                onSave = { form -> if (host != null) save(host, hosts, form) },
                onCancel = ::finish,
            )
        }
    }

    /** Approves [host] unless it is already, and hands it the action's settings. */
    private fun save(host: String, hosts: TaskerHosts, form: TaskerActionForm) {
        val token = hosts.tokenFor(host) ?: hosts.approve(host) ?: return finish()
        val action = TaskerAction(form.prompt, form.profile, form.chatId, form.timeoutSeconds, form.speak, token)
        val capabilities = intent.getIntExtra(TaskerContract.EXTRA_HOST_CAPABILITIES, 0)
        val result = Intent()
            .putExtra(TaskerContract.EXTRA_BUNDLE, action.toBundle())
            .putExtra(TaskerContract.EXTRA_BLURB, action.blurb())
        if (capabilities and TaskerContract.CAPABILITY_RELEVANT_VARIABLES != 0) {
            result.putExtra(TaskerContract.EXTRA_RELEVANT_VARIABLES, RELEVANT_VARIABLES)
        }
        // A host that waits for the reply is asked to wait long enough for it.
        if (capabilities and TaskerContract.CAPABILITY_SYNCHRONOUS != 0) {
            result.putExtra(TaskerContract.EXTRA_REQUESTED_TIMEOUT, TaskerAction.requestedTimeoutMs(action.timeoutSeconds))
        }
        setResult(Activity.RESULT_OK, result)
        finish()
    }

    private fun labelOf(packageName: String): String = try {
        packageManager.getApplicationLabel(packageManager.getApplicationInfo(packageName, 0)).toString()
    } catch (_: PackageManager.NameNotFoundException) {
        packageName
    }

    private companion object {
        /** What the action gives back, as Tasker lists it: the variable, its name, what it holds. */
        val RELEVANT_VARIABLES = arrayOf(
            "${TaskerContract.VAR_RESULT}\nReply\nWhat Hermes answered, or why there is no answer",
            "${TaskerContract.VAR_EXIT}\nExit code\n0 answered, 1 failed, 2 no reply in time",
            "${TaskerContract.VAR_CHAT}\nChat ID\nThe chat it ran in, to continue it in a later action",
        )
    }
}

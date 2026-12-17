package dev.hermeskotlin.android.automation

import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import dev.hermeskotlin.android.automation.tasker.TaskerConfigActivity
import dev.hermeskotlin.android.automation.tasker.TaskerFireReceiver
import dev.hermeskotlin.android.automation.tasker.TaskerHosts
import dev.hermeskotlin.core.settings.AppSettings
import dev.hermeskotlin.core.settings.SettingsStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

/**
 * The ways other apps get into Herald for automations, each off until its switch in Settings › Phone turns it on: the
 * headset's voice-command button ([VoiceCommandActivity]), the ask bar's intent ([AskBarActivity]), "Ask Hermes" in the
 * text-selection menu ([SelectionAskActivity]) and the Tasker action ([TaskerConfigActivity], [TaskerFireReceiver]).
 * Off, their components are disabled, so no other app can even find them (and the selection menu doesn't list Herald);
 * each also checks its switch again when started. Turning Tasker off forgets every app approved for it.
 */
class AutomationEntryPoints(private val context: Context, private val settings: SettingsStore, private val scope: CoroutineScope) {

    fun start() {
        scope.launch(Dispatchers.Default) {
            settings.settings.filterNotNull().map(::automationEntryStates).distinctUntilChanged().collect { states ->
                for ((component, on) in states) enable(component, on)
                if (states[AutomationEntry.Tasker] == false) TaskerHosts(context).forgetAll()
            }
        }
    }

    private fun enable(entry: AutomationEntry, on: Boolean) {
        val state = if (on) PackageManager.COMPONENT_ENABLED_STATE_ENABLED else PackageManager.COMPONENT_ENABLED_STATE_DISABLED
        for (component in components(entry)) {
            val name = ComponentName(context, component)
            if (context.packageManager.getComponentEnabledSetting(name) == state) continue
            runCatching { context.packageManager.setComponentEnabledSetting(name, state, PackageManager.DONT_KILL_APP) }
        }
    }

    private fun components(entry: AutomationEntry): List<Class<*>> = when (entry) {
        AutomationEntry.HeadsetButton -> listOf(VoiceCommandActivity::class.java)
        AutomationEntry.AskBar -> listOf(AskBarActivity::class.java)
        AutomationEntry.SelectionMenu -> listOf(SelectionAskActivity::class.java)
        AutomationEntry.Tasker -> listOf(TaskerConfigActivity::class.java, TaskerFireReceiver::class.java)
    }
}

/** One way in for automations, with its own switch. */
enum class AutomationEntry { HeadsetButton, AskBar, SelectionMenu, Tasker }

/** Which ways in [settings] turns on. */
fun automationEntryStates(settings: AppSettings): Map<AutomationEntry, Boolean> = mapOf(
    AutomationEntry.HeadsetButton to settings.automationHeadsetButton,
    AutomationEntry.AskBar to settings.automationAskBar,
    AutomationEntry.SelectionMenu to settings.automationSelectionMenu,
    AutomationEntry.Tasker to settings.automationTasker,
)

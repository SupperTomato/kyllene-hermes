package dev.hermeskotlin.android.automation.tasker

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.Bundle
import android.os.IBinder
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import dev.hermeskotlin.android.R
import dev.hermeskotlin.android.automation.automationAllows
import dev.hermeskotlin.core.automation.AutomationExit
import dev.hermeskotlin.core.automation.AutomationPromptRunner
import dev.hermeskotlin.core.automation.AutomationResult
import dev.hermeskotlin.core.connection.ForegroundHold
import dev.hermeskotlin.core.settings.SettingsStore
import dev.hermeskotlin.core.voice.InMemoryReadAloudVoices
import dev.hermeskotlin.core.voice.ReadAloudVoices
import dev.hermeskotlin.ui.voice.VoiceController
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.koin.core.context.GlobalContext

/**
 * Runs the prompts Tasker sends ([TaskerFireReceiver]) with Herald in the foreground meanwhile, so Android doesn't cut
 * the gateway socket or freeze the process while Hermes answers: one quiet notification while any runs. Each reply goes
 * back to the host as `%hermes_result` (with `%hermes_exit_code` and `%hermes_chat_id`), and is read aloud when the
 * action asks, in the gateway's voice as Read aloud reads.
 *
 * Android may refuse a foreground service started from the background (battery use "Restricted", say): the prompt then
 * runs all the same, and its reply may come late if the process is frozen meanwhile.
 */
class AutomationPromptService : Service() {

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        // Into the foreground first, always: a service started this way and stopped before it is a crash.
        try {
            ServiceCompat.startForeground(this, NOTIFICATION_ID, notification(this), ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
        } catch (e: Exception) {
            Log.w(TAG, "Couldn't go into the foreground", e)
            hold?.lost()
            stopSelf()
            return START_NOT_STICKY
        }
        // Every run ended while it was starting: it was left to stop here.
        if (hold?.started() != true) stopSelf()
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        hold?.stopped()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    companion object {
        private const val TAG = "TaskerAction"
        private const val CHANNEL = "automation"
        private const val NOTIFICATION_ID = 4101

        // All on the main thread: the receiver, the service's callbacks and the runs' ends.
        private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
        private var running = 0
        private var readings = 0L
        private var hold: ForegroundHold? = null

        /** Herald's own voice for replies read aloud, made once, as Read background results aloud has its own. */
        private val voice: VoiceController by lazy {
            val koin = GlobalContext.get()
            VoiceController(
                koin.get(), koin.get(), koin.get(), scope, koin.get(),
                readAloudVoices = koin.getOrNull<ReadAloudVoices>() ?: InMemoryReadAloudVoices(),
                readAloudKeepAlive = koin.getOrNull(),
            )
        }

        private fun holdFor(context: Context): ForegroundHold = hold ?: ForegroundHold(
            startService = {
                try {
                    ContextCompat.startForegroundService(context, Intent(context, AutomationPromptService::class.java))
                    true
                } catch (e: Exception) {
                    Log.w(TAG, "Couldn't start the foreground service; running without it", e)
                    false
                }
            },
            stopService = { context.stopService(Intent(context, AutomationPromptService::class.java)) },
        ).also { hold = it }

        /**
         * Runs [action] for its host, then answers through [completion] (the host's completion intent) when there is
         * one. On the main thread.
         */
        fun run(context: Context, action: TaskerAction, completion: String?) {
            val app = context.applicationContext
            running++
            holdFor(app).hold()
            scope.launch {
                val result = try {
                    answer(action)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    AutomationResult(AutomationExit.Failed, e.message ?: "The action failed.")
                }
                completion?.let { finish(app, it, result) }
                val gateway = result.gateway
                if (action.speak && result.exit == AutomationExit.Ok && gateway != null) {
                    voice.readAloud("automation-${++readings}", result.text, gateway, result.profile)
                }
                if (--running == 0) hold?.release()
            }
        }

        /**
         * Runs [prompt] for another of the app's own automations (entry3's context triggers), under the same foreground
         * hold; [done] gets the result on the main thread, and it's read aloud when [speak]. The caller checked its own
         * switch.
         */
        fun runOwn(context: Context, prompt: dev.hermeskotlin.core.automation.AutomationPrompt, speak: Boolean, done: (AutomationResult) -> Unit) {
            val app = context.applicationContext
            running++
            holdFor(app).hold()
            scope.launch {
                val result = try {
                    val koin = GlobalContext.get()
                    val runner = AutomationPromptRunner(koin.get(), koin.get(), koin.get(), koin.get(), koin.get(), koin.get(), koin.get())
                    withContext(Dispatchers.Default) { runner.run(prompt) }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    AutomationResult(AutomationExit.Failed, e.message ?: "The prompt failed.")
                }
                runCatching { done(result) }
                val gateway = result.gateway
                if (speak && result.exit == AutomationExit.Ok && gateway != null) {
                    voice.readAloud("automation-${++readings}", result.text, gateway, result.profile)
                }
                if (--running == 0) hold?.release()
            }
        }

        private suspend fun answer(action: TaskerAction): AutomationResult {
            val koin = GlobalContext.get()
            if (!automationAllows(koin.get<SettingsStore>()) { it.automationTasker }) {
                return AutomationResult(AutomationExit.Failed, "Tasker actions are off in Herald's settings.")
            }
            val runner = AutomationPromptRunner(koin.get(), koin.get(), koin.get(), koin.get(), koin.get(), koin.get(), koin.get())
            return withContext(Dispatchers.Default) { runner.run(action.toPrompt()) }
        }

        /** Tells the waiting host how it went: the action always ran, and its outcome is in the variables. */
        private fun finish(context: Context, completion: String, result: AutomationResult) {
            try {
                val (intent, delivery) = taskerCompletion(completion, result)
                when (delivery) {
                    CompletionDelivery.ForegroundService -> ContextCompat.startForegroundService(context, intent)
                    CompletionDelivery.Service -> context.startService(intent)
                    CompletionDelivery.Broadcast -> context.sendBroadcast(intent)
                }
            } catch (e: Exception) {
                Log.w(TAG, "Couldn't answer the automation app", e)
            }
        }

        private fun notification(context: Context): Notification {
            val manager = context.getSystemService(NotificationManager::class.java)
            if (manager.getNotificationChannel(CHANNEL) == null) {
                manager.createNotificationChannel(
                    NotificationChannel(CHANNEL, context.getString(R.string.port2_automation_channel), NotificationManager.IMPORTANCE_LOW),
                )
            }
            return NotificationCompat.Builder(context, CHANNEL)
                .setSmallIcon(R.drawable.ic_notification)
                .setContentTitle(context.getString(R.string.port2_automation_running))
                .setOngoing(true)
                .setSilent(true)
                .build()
        }
    }
}

/** The variables a reply gives back to its host. */
internal fun taskerVariables(result: AutomationResult): Bundle = Bundle().apply {
    putString(TaskerContract.VAR_RESULT, result.text)
    putString(TaskerContract.VAR_EXIT, result.exit.code.toString())
    putString(TaskerContract.VAR_CHAT, result.chatId.orEmpty())
}

/** How a host takes the outcome back: a service of its own (in the foreground or not), or a broadcast. */
internal enum class CompletionDelivery { ForegroundService, Service, Broadcast }

/**
 * The host's [completion] intent with [result] in it, and how to deliver it, as TaskerPlugin.Setting.signalFinish does:
 * a host that names a service of its own in the intent (Tasker on Android 8 and later) has that service started, in the
 * foreground when it asks; any other host gets a broadcast.
 */
internal fun taskerCompletion(
    completion: String,
    result: AutomationResult,
    sdk: Int = Build.VERSION.SDK_INT,
): Pair<Intent, CompletionDelivery> {
    val intent = Intent.parseUri(completion, Intent.URI_INTENT_SCHEME)
        .putExtra(TaskerContract.EXTRA_RESULT_CODE, TaskerContract.RESULT_OK)
        .putExtra(TaskerContract.EXTRA_VARIABLES, taskerVariables(result))
    val servicePackage = intent.getStringExtra(TaskerContract.EXTRA_CALL_SERVICE_PACKAGE)
    val service = intent.getStringExtra(TaskerContract.EXTRA_CALL_SERVICE)
    if (servicePackage == null || service == null || !intent.hasExtra(TaskerContract.EXTRA_CALL_SERVICE_FOREGROUND)) {
        return intent to CompletionDelivery.Broadcast
    }
    intent.setComponent(ComponentName(servicePackage, service))
    val foreground = intent.getBooleanExtra(TaskerContract.EXTRA_CALL_SERVICE_FOREGROUND, false) && sdk >= 26
    val delivery = if (foreground) CompletionDelivery.ForegroundService else CompletionDelivery.Service
    return intent to delivery
}

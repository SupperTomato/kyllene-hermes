package dev.hermeskotlin.android.automation.tasker

import android.os.Bundle
import dev.hermeskotlin.core.automation.AutomationPrompt

/**
 * The Locale plugin API and Tasker's extensions to it, as Herald's action uses them: Tasker opens the action's settings
 * with [ACTION_EDIT] and fires it with [ACTION_FIRE]; a host that runs actions synchronously waits for the reply
 * ([RESULT_PENDING], then the completion intent) and gets it back as local variables. The values are TaskerPlugin.java's
 * (joaomgcd/TaskerPluginSample, taskerpluginlibrary).
 */
internal object TaskerContract {
    const val ACTION_EDIT = "com.twofortyfouram.locale.intent.action.EDIT_SETTING"
    const val ACTION_FIRE = "com.twofortyfouram.locale.intent.action.FIRE_SETTING"
    const val EXTRA_BUNDLE = "com.twofortyfouram.locale.intent.extra.BUNDLE"
    const val EXTRA_BLURB = "com.twofortyfouram.locale.intent.extra.BLURB"

    private const val TASKER = "net.dinglisch.android.tasker."
    const val EXTRA_HOST_CAPABILITIES = TASKER + "extras.HOST_CAPABILITIES"
    const val CAPABILITY_RETURN_VARIABLES = 2
    const val CAPABILITY_VARIABLE_REPLACEMENT = 8
    const val CAPABILITY_RELEVANT_VARIABLES = 16
    const val CAPABILITY_SYNCHRONOUS = 32
    const val EXTRA_REQUESTED_TIMEOUT = TASKER + "extras.REQUESTED_TIMEOUT"
    const val EXTRA_RELEVANT_VARIABLES = TASKER + "RELEVANT_VARIABLES"
    const val BUNDLE_VARIABLE_REPLACE_KEYS = TASKER + "extras.VARIABLE_REPLACE_KEYS"
    const val EXTRA_COMPLETION_INTENT = TASKER + "extras.COMPLETION_INTENT"
    const val EXTRA_RESULT_CODE = TASKER + "extras.RESULT_CODE"
    const val EXTRA_VARIABLES = TASKER + "extras.VARIABLES"

    // Tasker on Android 8 and later names a service of its own in the completion intent, to be started with the
    // outcome instead of a broadcast (TaskerPlugin.Setting.signalFinish).
    const val EXTRA_CALL_SERVICE_PACKAGE = TASKER + "EXTRA_CALL_SERVICE_PACKAGE"
    const val EXTRA_CALL_SERVICE = TASKER + "EXTRA_CALL_SERVICE"
    const val EXTRA_CALL_SERVICE_FOREGROUND = TASKER + "EXTRA_CALL_SERVICE_FOREGROUND"

    /** Activity.RESULT_OK: the action ran; how it went is in [VAR_EXIT]. */
    const val RESULT_OK = -1

    /** Activity.RESULT_FIRST_USER + 2: the reply comes later, through the completion intent. */
    const val RESULT_PENDING = 3

    /** Longest wait a host allows an action. */
    const val MAX_TIMEOUT_MS = 3_599_000

    const val VAR_RESULT = "%hermes_result"
    const val VAR_EXIT = "%hermes_exit_code"
    const val VAR_CHAT = "%hermes_chat_id"
}

/**
 * One Tasker action's settings, as the host stores them: [prompt] (Tasker fills in its %variables before firing), in a
 * new chat on [profile] or the stored chat [chatId], waiting [timeoutSeconds] for the reply, [speak] reading it aloud.
 * [token] is the host's approval ([TaskerHosts]).
 */
data class TaskerAction(
    val prompt: String = "",
    val profile: String = "",
    val chatId: String = "",
    val timeoutSeconds: Int = DEFAULT_TIMEOUT_S,
    val speak: Boolean = false,
    val token: String = "",
) {
    /** What the runner is asked. */
    fun toPrompt() = AutomationPrompt(
        text = prompt,
        profile = profile.trim().takeIf { it.isNotEmpty() && !it.startsWith('%') },
        chatId = chatId.trim().takeIf { it.isNotEmpty() && !it.startsWith('%') },
        timeoutMs = timeoutSeconds.coerceIn(MIN_TIMEOUT_S, MAX_TIMEOUT_S) * 1000L,
    )

    fun toBundle(): Bundle = Bundle().apply {
        putInt(KEY_VERSION, 1)
        putString(KEY_PROMPT, prompt)
        putString(KEY_PROFILE, profile)
        putString(KEY_CHAT, chatId)
        putInt(KEY_TIMEOUT, timeoutSeconds.coerceIn(MIN_TIMEOUT_S, MAX_TIMEOUT_S))
        putBoolean(KEY_SPEAK, speak)
        putString(KEY_TOKEN, token)
        // Tasker replaces its %variables in these before each fire.
        putString(TaskerContract.BUNDLE_VARIABLE_REPLACE_KEYS, listOf(KEY_PROMPT, KEY_PROFILE, KEY_CHAT).joinToString(" "))
    }

    /** What Tasker shows for the action in the task: its prompt, cut short. */
    fun blurb(): String = prompt.trim().replace('\n', ' ').let { if (it.length > BLURB_MAX) it.take(BLURB_MAX - 1) + "…" else it }

    companion object {
        const val DEFAULT_TIMEOUT_S = 60
        const val MIN_TIMEOUT_S = 5
        const val MAX_TIMEOUT_S = 30 * 60
        private const val BLURB_MAX = 60
        private const val KEY = "dev.hermeskotlin.tasker."
        const val KEY_VERSION = KEY + "VERSION"
        const val KEY_PROMPT = KEY + "PROMPT"
        const val KEY_PROFILE = KEY + "PROFILE"
        const val KEY_CHAT = KEY + "CHAT"
        const val KEY_TIMEOUT = KEY + "TIMEOUT"
        const val KEY_SPEAK = KEY + "SPEAK"
        const val KEY_TOKEN = KEY + "TOKEN"

        /** The settings in [bundle]; the defaults where it has none (a new action). */
        fun from(bundle: Bundle?): TaskerAction {
            if (bundle == null) return TaskerAction()
            return TaskerAction(
                prompt = bundle.getString(KEY_PROMPT).orEmpty(),
                profile = bundle.getString(KEY_PROFILE).orEmpty(),
                chatId = bundle.getString(KEY_CHAT).orEmpty(),
                timeoutSeconds = bundle.getInt(KEY_TIMEOUT, DEFAULT_TIMEOUT_S),
                speak = bundle.getBoolean(KEY_SPEAK, false),
                token = bundle.getString(KEY_TOKEN).orEmpty(),
            )
        }

        /** How long the host should wait for the action: the reply's wait and a little for the connection, at most an hour. */
        fun requestedTimeoutMs(timeoutSeconds: Int): Int =
            ((timeoutSeconds.coerceIn(MIN_TIMEOUT_S, MAX_TIMEOUT_S) + 20) * 1000).coerceAtMost(TaskerContract.MAX_TIMEOUT_MS)
    }
}
